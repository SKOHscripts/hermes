package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val TIMEOUT_MILLIS = 20_000L

/**
 * The client a connector derives from its caller's (providers R3, R7, R19): it never follows a redirection, gives up on
 * an attempt after 20 s, connection included, and retries a read up to [retries] more times. For a connector that only
 * sends queries, [readsOnly], a POST is a read too (R35).
 */
internal fun HttpClient.forTracker(retries: Int, readsOnly: Boolean = false): HttpClient {
    require(retries >= 0) { "retries must be 0 or more" }
    return config {
        followRedirects = false // the token header would follow the redirection to another host
        expectSuccess = false
        install(HttpTimeout) { requestTimeoutMillis = TIMEOUT_MILLIS }
        install(HttpRequestRetry) {
            maxRetries = retries
            retryIf { _, _ -> false } // Ktor's default retries 5xx answers
            // A read only: common code cannot tell whether a failed write reached the tracker (R7).
            retryOnExceptionIf { request, cause ->
                (readsOnly || request.method == HttpMethod.Get) && !isTimeout(cause) && cause !is CancellationException
            }
            delayMillis { retry -> 500L shl (retry - 1) } // 0.5 s, 1 s, 2 s
        }
    }
}

/** Sends one request to [url]; a failure before any answer is the "cannot reach [host]" error with its description (R5, R6). */
internal suspend fun HttpClient.sendOrUnreachable(host: String, url: String, build: HttpRequestBuilder.() -> Unit): HttpResponse = try {
    request(url, build)
} catch (e: Exception) {
    if (e is CancellationException) currentCoroutineContext().ensureActive() // a timeout is a failure, a cancellation is not
    val detail = e.message ?: e::class.simpleName ?: "unknown error"
    val kind = if (isTimeout(e)) "timeout" else "connect"
    throw TrackerException(TrackerError.Unreachable(host, detail), ErrorDescription.Network(kind, url, detail))
}

/** The 20 s time-out, or the engine's own connect or socket time-out (CIO's fires first on a silent host). */
private fun isTimeout(e: Throwable) = e is HttpRequestTimeoutException || e is ConnectTimeoutException || e is SocketTimeoutException
