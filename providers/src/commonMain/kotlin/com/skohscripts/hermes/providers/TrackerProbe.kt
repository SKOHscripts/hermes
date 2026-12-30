package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.profile.GITHUB
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The most work items of a project that the connectors of GitLab and of GitHub read (providers R2, R35). */
const val MOST_WORK_ITEMS = 10_000

/** How many requests of a Redmine project HERMES was measured to hold on its lists for each GB of memory (storage R38): the reading has no bound. */
const val REQUESTS_PER_GB = 50_000

/** What a token may do in a project, as far as its tracker says it (settings R20). */
enum class TokenRights { WRITES, READS, UNSAID }

/** What one reading of a tracker says (settings R20): the [name] that the project has there and how many [items] it holds, each `null` when the tracker does not say, and the [rights] of the token. */
data class TrackerProbe(val name: String?, val items: Int?, val rights: TokenRights)

/** The scopes of a GitHub token that write in a public project. */
private val GITHUB_WRITES = setOf("repo", "public_repo")

/** The least access level that changes any work item of a project of GitLab: Reporter. */
private const val REPORTER = 20

/**
 * Reads the [project] of the tracker of this [provider] at [apiUrl] once, with [token], and writes nothing (settings R20). A failure is the
 * error that its connector gives (providers R5); the token goes to [apiUrl] only and follows no redirection. A blank project is
 * read for Redmine only, where a request is known by its number.
 */
suspend fun HttpClient.probe(provider: String, apiUrl: String, project: String, token: String): TrackerProbe {
    if (token.isEmpty()) throw TrackerException(TrackerError.NoToken())
    val reader = Reader(forTracker(retries = 0), apiUrl.trimEnd('/'), project, token)
    return when (provider) {
        GITHUB -> reader.github()
        "redmine" -> reader.redmine()
        else -> reader.gitlab()
    }
}

private class Reader(private val client: HttpClient, private val apiUrl: String, private val project: String, private val token: String) {
    suspend fun gitlab(): TrackerProbe {
        val own: HttpRequestBuilder.() -> Unit = { header("PRIVATE-TOKEN", token) }
        val at = "$apiUrl/projects/${project.encodeURLParameter()}"
        val read = json(at, own)
        val scopes = unlessRefused { json("$apiUrl/personal_access_tokens/self", own)["scopes"].list().map { it.text() } }
        val level = listOf("project_access", "group_access").mapNotNull { read["permissions"][it]["access_level"].text().toIntOrNull() }.maxOrNull()
        val rights = when {
            scopes != null && "api" !in scopes || level != null && level < REPORTER -> TokenRights.READS
            scopes != null && level != null -> TokenRights.WRITES
            else -> TokenRights.UNSAID
        }
        val items = unlessRefused { json("$at/issues_statistics", own)["statistics"]["counts"]["all"].text().toIntOrNull() }
        return TrackerProbe(read["name_with_namespace"].text().ifEmpty { throw TrackerException(TrackerError.UnexpectedAnswer("no project")) }, items, rights)
    }

    suspend fun github(): TrackerProbe {
        val query = "query Project(\$owner: String!, \$name: String!) { repository(owner: \$owner, name: \$name) { nameWithOwner viewerPermission issues { totalCount } } }"
        val body = buildJsonObject {
            put("query", query)
            putJsonObject("variables") { put("owner", project.substringBefore('/')); put("name", project.substringAfter('/')) }
        }
        val (response, answer) = answer((if (apiUrl.endsWith("/api/v3")) apiUrl.removeSuffix("/v3") else apiUrl) + "/graphql") {
            method = HttpMethod.Post
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        val repository = answer["data"]["repository"] as? JsonObject
        if (repository == null) {
            val types = answer["errors"].list().map { it["type"].text() }
            throw TrackerException(
                when {
                    types.any { it.startsWith("RATE_LIMIT") } -> TrackerError.LimitReached(null)
                    "FORBIDDEN" in types -> TrackerError.AccessDenied(project)
                    "NOT_FOUND" in types -> TrackerError.ProjectNotFound(project)
                    else -> TrackerError.UnexpectedAnswer("no repository")
                },
            )
        }
        // A token limited to some projects has no scopes: GitHub then says what the person may do, and not what the token may.
        val scopes = response.headers["X-OAuth-Scopes"]?.split(',')?.map { it.trim() }
        val rights = when {
            repository["viewerPermission"].text() == "READ" || scopes != null && scopes.none { it in GITHUB_WRITES } -> TokenRights.READS
            scopes != null -> TokenRights.WRITES
            else -> TokenRights.UNSAID
        }
        return TrackerProbe(repository["nameWithOwner"].text(), repository["issues"]["totalCount"].text().toIntOrNull(), rights)
    }

    /** Redmine does not say what a key may do. */
    suspend fun redmine(): TrackerProbe {
        val own: HttpRequestBuilder.() -> Unit = { header("X-Redmine-API-Key", token) }
        fun total(answer: JsonElement) = answer["total_count"].text().toIntOrNull()
        if (project.isEmpty()) return TrackerProbe(null, total(json("$apiUrl/issues.json?status_id=*&limit=1", own)), TokenRights.UNSAID)
        val at = "$apiUrl/projects/${project.encodeURLParameter()}"
        val name = json("$at.json", own)["project"]["name"].text().ifEmpty { throw TrackerException(TrackerError.UnexpectedAnswer("no project")) }
        return TrackerProbe(name, unlessRefused { total(json("$at/issues.json?status_id=*&limit=1", own)) }, TokenRights.UNSAID)
    }

    /** What [read] gives, or nothing when the tracker refuses it: the project was read, which is what counts. */
    private suspend fun <T> unlessRefused(read: suspend () -> T): T? = try {
        read()
    } catch (e: TrackerException) {
        null
    }

    private suspend fun json(url: String, build: HttpRequestBuilder.() -> Unit): JsonElement = answer(url, build).second

    /** One answer and its JSON; a status outside 2xx is the error of the connectors (providers R5, R20, R35). */
    private suspend fun answer(url: String, build: HttpRequestBuilder.() -> Unit): Pair<HttpResponse, JsonElement> {
        val response = client.sendOrUnreachable(Url(url).host, url, build)
        val status = response.status.value
        val text = response.bodyAsText()
        if (status in 200..299) return response to client.decoded(text) { Json.parseToJsonElement(it) }
        val reason = when {
            status == 401 -> TrackerError.TokenRefused()
            status == 429 || status == 403 && "rate limit" in text -> TrackerError.LimitReached(response.headers[HttpHeaders.RetryAfter]?.toLongOrNull())
            status == 403 -> TrackerError.AccessDenied(project)
            status == 404 && project.isNotEmpty() -> TrackerError.ProjectNotFound(project)
            status in 300..399 -> TrackerError.Redirection(response.headers[HttpHeaders.Location] ?: "no address")
            else -> TrackerError.HttpStatus(status)
        }
        throw TrackerException(reason, ErrorDescription.Http.of(status, url, text))
    }
}
