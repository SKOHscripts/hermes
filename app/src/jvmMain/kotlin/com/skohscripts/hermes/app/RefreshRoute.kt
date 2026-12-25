package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.request.host
import io.ktor.server.request.port
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.P
import kotlinx.html.p
import kotlinx.html.span
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicReference

private val REFRESH_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** The pages a refresh returns to (work-queues R25): never an address a form could name. */
private val REFRESH_PAGES = setOf("/to-do", "/work-items", "/milestones")

/** What an action left for the next page (application-theme R27): its sentence, and whether the action [failed], wholly or for some of what was asked. */
internal class Said(val text: String, val failed: Boolean)

/** What the last action said, kept in memory until a page shows it, once (work-queues R25). */
internal class Notice {
    private val said = AtomicReference<Said?>()

    /** Keeps [value], the sentence of an action that did what was asked, or that [failed] (application-theme R27). */
    fun set(value: String, failed: Boolean = false) = said.set(Said(value, failed))

    fun take(): Said? = said.getAndSet(null)
}

/** `POST /refresh` (work-queues R25): refreshes the cache of [profile]'s project from [tracker], one refresh at a time. */
internal fun Application.refreshRoute(profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit, record: Record? = null) {
    val refreshing = Mutex()
    routing {
        post("/refresh") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            refreshing.withLock {
                try {
                    val counts = refreshCache(tracker, store, profile.deliveryTracker, profile.tracking(), record)
                    notice.set(message("refresh.done", counts.items, counts.open, counts.closed, counts.pruned))
                } catch (e: TrackerException) {
                    val failed = message("refresh.failed", e.message.orEmpty())
                    err("refresh: $failed")
                    notice.set(failed, failed = true)
                }
            }
            call.seeOther(call.request.queryParameters["back"].takeIf { it in REFRESH_PAGES } ?: "/to-do")
        }
        // The same lock as the refresh: the entry days it reads are those it corrects.
        post("/refresh/history") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            refreshing.withLock {
                try {
                    val counts = backfillHistory(tracker, store, profile.deliveryTracker, profile.dependencies, record)
                    notice.set(
                        if (counts.items + counts.skipped == 0) message("backfill.empty") else message("backfill.done", counts.items, counts.releases, counts.stays, counts.skipped),
                    )
                } catch (e: TrackerException) {
                    val failed = message("backfill.failed", e.message.orEmpty())
                    err("history: $failed")
                    notice.set(failed, failed = true)
                }
            }
            call.seeOther("/milestones")
        }
    }
}

/** The time of the last refresh of [delivery]'s project in the machine's time zone, `null` when there was none. */
internal fun LocalStore.refreshTime(delivery: DeliveryTrackerSettings): String? =
    refreshedAt(delivery.apiUrl, delivery.project)?.let(::localTime)

/** [instant] as a page shows a time: `yyyy-MM-dd HH:mm` in the machine's time zone. */
internal fun localTime(instant: Instant): String = instant.atZone(ZoneId.systemDefault()).format(REFRESH_TIME)

/** The refresh line, the end of the line under a title (work-queues R25): the time of the last refresh, or that there was none. */
internal fun P.refreshed(refreshedAt: String?) {
    +" · "
    if (refreshedAt == null) {
        +message("refresh.never")
    } else {
        +message("refresh.last")
        +" "
        span("mono") { +refreshedAt }
    }
}

/** The "Refresh" button beside a title (work-queues R25), a text button whose form returns to [back]. */
internal fun FlowContent.refreshButton(back: String) = form(action = "/refresh?back=${back.encodeURLParameter()}", method = FormMethod.post) {
    button(type = ButtonType.submit, classes = TEXT_BUTTON) { +message("refresh.button") }
}

/** The days after which the history of the tracker is to read again (storage R26). */
internal const val HISTORY_STALE_DAYS = 30

/** What the page of the milestones says of the history of the tracker (storage R26): when it was read, and whether it is to read again on [today]. */
internal fun historySentence(readAt: Instant?, today: java.time.LocalDate): String {
    val days = readAt?.let { java.time.temporal.ChronoUnit.DAYS.between(it.atZone(ZoneId.systemDefault()).toLocalDate(), today) }
    return when {
        readAt == null || days == null -> message("backfill.never")
        days >= HISTORY_STALE_DAYS -> message("backfill.stale", localTime(readAt), days)
        else -> message("backfill.last", localTime(readAt))
    }
}

/** "Read the history", among the buttons of the page of the milestones (storage R26). */
internal fun FlowContent.historyButton() = form(action = "/refresh/history", method = FormMethod.post) {
    button(type = ButtonType.submit) { +message("backfill.button") }
}

/** The fields of the form sent, none when the call carries no form: a button without a field may be sent without one. */
internal suspend fun ApplicationCall.form(): Parameters =
    if (request.contentType().match(ContentType.Application.FormUrlEncoded)) receiveParameters() else Parameters.Empty

internal suspend fun ApplicationCall.seeOther(address: String) {
    response.header(HttpHeaders.Location, address)
    respond(HttpStatusCode.SeeOther)
}

/**
 * Whether a form comes from a page of another site (work-queues R34): its `Origin` is not the address the request was
 * sent to, as a browser writes it, without the port for 80.
 */
internal fun ApplicationCall.fromAnotherSite(): Boolean {
    val origin = request.header(HttpHeaders.Origin) ?: return false
    val host = request.host()
    val port = request.port()
    return !origin.equals(if (port == 80) "http://$host" else "http://$host:$port", ignoreCase = true)
}
