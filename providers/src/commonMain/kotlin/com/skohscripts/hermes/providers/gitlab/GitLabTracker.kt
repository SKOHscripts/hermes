package com.skohscripts.hermes.providers.gitlab

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Reads the work items of [project] from the GitLab API at [apiUrl] (skeleton R1 to R5). [client] brings the engine:
 * CIO in the application, Curl in WALL-E; the connector derives its own client from it, which never follows a
 * redirection and gives up on a request after 20 s, connection included.
 */
class GitLabTracker(
    private val apiUrl: String,
    private val project: String,
    private val token: String,
    client: HttpClient,
) : DeliveryTracker {
    private val client = client.config {
        followRedirects = false // the token header would follow the redirection to another host (R3)
        expectSuccess = false
        install(HttpTimeout) { requestTimeoutMillis = TIMEOUT_MILLIS }
    }
    private val host = Url(apiUrl).host

    override suspend fun workItems(): List<WorkItem> {
        val byNumber = mutableMapOf<Long, WorkItem>() // a duplicate number keeps the item read last
        var page = 1
        while (true) {
            val url = "$apiUrl/projects/${project.encodeURLParameter()}/issues?state=all&order_by=created_at&sort=asc&per_page=100&page=$page"
            val response = request(HttpMethod.Get, url)
            for (item in decode(response.bodyAsText())) byNumber[item.number] = item
            // Only X-Next-Page: GitLab leaves out its totals above 10,000 items (R2).
            val next = response.headers["X-Next-Page"]
            if (next.isNullOrEmpty()) break
            val nextPage = next.toIntOrNull() ?: throw unexpected("X-Next-Page $next")
            if (page == MAX_PAGES) throw TrackerException(TrackerError.TooManyItems())
            if (nextPage <= page) throw unexpected("page $nextPage follows page $page")
            page = nextPage
        }
        return byNumber.values.sortedBy { it.number }
    }

    /** Every request goes through here: GET only, with the token (R3, R4). The write guards of later slices go here. */
    internal suspend fun request(method: HttpMethod, url: String): HttpResponse {
        if (method != HttpMethod.Get) throw TrackerException(TrackerError.WritesNotAvailable())
        val response = try {
            client.request(url) {
                this.method = method
                header("PRIVATE-TOKEN", token)
            }
        } catch (e: Exception) {
            if (e is CancellationException) currentCoroutineContext().ensureActive() // a timeout is a failure, a cancellation is not
            throw TrackerException(TrackerError.Unreachable(host, e.message ?: e::class.simpleName ?: "unknown error"))
        }
        val status = response.status.value
        throw TrackerException(
            when (status) {
                200 -> return response
                401 -> TrackerError.TokenRefused()
                403 -> TrackerError.AccessDenied(project)
                404 -> TrackerError.ProjectNotFound(project)
                in 300..399 -> TrackerError.Redirection(response.headers[HttpHeaders.Location] ?: "no address")
                else -> TrackerError.HttpStatus(status)
            },
        )
    }

    private fun decode(body: String): List<WorkItem> {
        val issues = try {
            json.decodeFromString(ListSerializer(GitLabIssue.serializer()), body)
        } catch (e: IllegalArgumentException) { // SerializationException included
            throw unexpected(e.message.orEmpty().lineSequence().first())
        }
        return issues.map {
            val state = when (it.state) {
                "opened" -> WorkItemState.OPEN
                "closed" -> WorkItemState.CLOSED
                else -> throw unexpected("state ${it.state} of work item #${it.iid}")
            }
            WorkItem(it.iid, it.title, state, it.webUrl)
        }
    }

    private fun unexpected(detail: String) = TrackerException(TrackerError.UnexpectedAnswer(detail))

    /** The four fields the skeleton reads of a GitLab issue; the others are ignored. */
    @Serializable
    private class GitLabIssue(val iid: Long, val title: String, val state: String, @SerialName("web_url") val webUrl: String)

    private companion object {
        const val MAX_PAGES = 100
        const val TIMEOUT_MILLIS = 20_000L
        val json = Json { ignoreUnknownKeys = true }
    }
}
