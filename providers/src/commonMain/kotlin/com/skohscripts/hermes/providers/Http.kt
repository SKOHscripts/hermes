package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.Allowance
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.NoAnswer
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.TrackerProxy
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.request
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.fromHttpToGmtDate
import io.ktor.util.AttributeKey
import io.ktor.util.network.UnresolvedAddressException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

private const val TIMEOUT_MILLIS = 20_000L

/** The proxy of a client, set by whoever builds it, so that a tracker out of reach names it (providers R5, R30). */
val PROXY = AttributeKey<TrackerProxy>("proxy")

/** Where a client says the words of its engine and of the decoder, which no message holds (providers R5); set by whoever builds it. */
val ERROR_OUTPUT = AttributeKey<(String) -> Unit>("error output")

/** What Java, then libcurl, say of a certificate that no authority of the machine signed; libcurl says so of every one it refuses. */
private val UNTRUSTED = listOf("certification path", "CURLE_PEER_FAILED_VERIFICATION", "CURLE_SSL_CACERT")

/**
 * The client a connector derives from its caller's (providers R3, R7, R19): it never follows a redirection, gives up on
 * an attempt after 20 s, connection included, and retries a read up to [retries] more times. For a client that sends
 * queries only, [readsOnly], a POST is a read too (R35).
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

/**
 * Sends one request to [url]; a failure before any answer is the "cannot reach [host]" error with its description (R5,
 * R6). A request that [build] cannot make is not sent: the token is its only header that is not HERMES's own (R5, R20).
 */
internal suspend fun HttpClient.sendOrUnreachable(host: String, url: String, build: HttpRequestBuilder.() -> Unit): HttpResponse {
    val built = try {
        HttpRequestBuilder().apply { url(url) }.apply(build)
    } catch (e: IllegalArgumentException) {
        throw TrackerException(TrackerError.TokenNotSendable())
    }
    return try {
        request(built)
    } catch (e: Exception) {
        if (e is CancellationException) currentCoroutineContext().ensureActive() // a timeout is a failure, a cancellation is not
        val detail = e.message ?: e::class.simpleName ?: "unknown error"
        val described = ErrorDescription.Network(if (isTimeout(e)) "timeout" else "connect", url, detail)
        val why = when {
            isTimeout(e) -> NoAnswer.SILENT
            e is UnresolvedAddressException || "CURLE_COULDNT_RESOLVE_HOST" in detail -> NoAnswer.UNKNOWN_NAME
            UNTRUSTED.any { it in detail } -> NoAnswer.UNTRUSTED_CERTIFICATE
            // What is left of libcurl speaks of SSL without a certificate: a connection that failed.
            described.tlsHint && "CURLE_" !in detail -> NoAnswer.WRONG_CERTIFICATE
            else -> NoAnswer.FAILED
        }
        attributes.getOrNull(ERROR_OUTPUT)?.invoke("cannot reach $host: $detail")
        throw TrackerException(TrackerError.Unreachable(host, why, attributes.getOrNull(PROXY)), described)
    }
}

/**
 * The seconds left until [epoch], which the tracker counts on its own clock (providers R35, R48): that of the `Date` of this answer, or this
 * machine's when it has none.
 */
internal fun HttpResponse.secondsUntil(epoch: Long): Long {
    val answered = headers[HttpHeaders.Date]?.let { runCatching { it.fromHttpToGmtDate().timestamp / 1000 }.getOrNull() }
    return epoch - (answered ?: Clock.System.now().epochSeconds)
}

/**
 * What this answer says is left of the limit of requests of its tracker (providers R48), by the headers of GitHub, then by those of GitLab, whose
 * `RateLimit-Limit` is that of one minute whatever the period: `null` when it does not say it whole.
 */
internal fun HttpResponse.allowance(): Allowance? {
    fun number(name: String) = headers[name]?.toLongOrNull()
    val left = number("x-ratelimit-remaining") ?: number("RateLimit-Remaining") ?: return null
    val limit = number("x-ratelimit-limit") ?: number("RateLimit-Observed")?.let { it + left } ?: return null
    val until = number("x-ratelimit-reset") ?: number("RateLimit-Reset") ?: return null
    return Allowance(limit, left, Clock.System.now() + secondsUntil(until).seconds)
}

/** What [read] makes of the [body] of an answer (providers R5); a web page, or a body that does not decode, is an unexpected answer. */
internal inline fun <T> HttpClient.decoded(body: String, read: (String) -> T): T {
    // Before the decoder: some take a page for a plain text.
    if (body.trimStart().startsWith('<')) throw TrackerException(TrackerError.WebPage())
    return try {
        read(body)
    } catch (e: IllegalArgumentException) { // SerializationException included
        attributes.getOrNull(ERROR_OUTPUT)?.invoke("unexpected answer from the tracker: ${e.message.orEmpty().lineSequence().first()}")
        throw TrackerException(TrackerError.UnexpectedAnswer("it cannot be read"))
    }
}

/** The 20 s time-out, or the engine's own connect or socket time-out (CIO's fires first on a silent host). */
private fun isTimeout(e: Throwable) = e is HttpRequestTimeoutException || e is ConnectTimeoutException || e is SocketTimeoutException
