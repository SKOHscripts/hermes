package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.backlog.CutReading
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.request.host
import io.ktor.server.request.port
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
import kotlinx.html.id

private val REFRESH_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** The pages a refresh returns to (work-queues R25): never an address a form could name. */
private val REFRESH_PAGES = setOf("/to-do", INSIGHTS_PAGE, "/work-items", "/milestones", "/product")

/** The address of the page of a release (forecast R35), whose title is encoded: one or two parts under "/milestones", nothing else; or that of a product release (product R67). */
private val RELEASE_PAGE = Regex("""/milestones(/[^/?#\s]+){1,2}|/product/releases/\d+""")

/** What an action left for the next page (application-theme R27): its sentence, whether the action [failed], wholly or for some of what was asked, and what to do about it (providers R46). */
internal class Said(val text: String, val failed: Boolean, val advice: List<Advice> = emptyList())

/** What the last action said, kept in memory until a page shows it, once (work-queues R25). */
internal class Notice {
    private val said = AtomicReference<Said?>()

    /** Keeps [value], the sentence of an action that did what was asked, or that [failed] (application-theme R27). */
    fun set(value: String, failed: Boolean = false) = set(Said(value, failed))

    fun set(value: Said) = said.set(value)

    fun take(): Said? = said.getAndSet(null)
}

/**
 * `POST /refresh` (work-queues R25) of every one of [trackers] (product R8), one at a time, and never beside what HERMES reads by itself with
 * [auto], under the same lock (storage R28); and `POST /refresh/history` (storage R26), whose readings wait for none of them. Both return
 * to the trackers that the page showed (product R43).
 */
internal fun Application.refreshRoute(trackers: List<Reached>, store: LocalStore, notice: Notice, err: (String) -> Unit, refreshing: Mutex = Mutex(), auto: AutoRefresh? = null, history: HistoryReading = HistoryReading(trackers, store, err)) {
    val names = trackers.mapNotNull { it.name }
    routing {
        post("/refresh") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val known = auto?.last
            refreshing.withLock {
                // What HERMES read by itself while this form waited is not read again (storage R28).
                val brought = auto?.last?.takeIf { it !== known }.orEmpty()
                val read = brought + refreshProduct(trackers - brought.map { it.of }.toSet(), store, trackers)
                withContext(Dispatchers.IO) { auto?.asked(read) }
                notice.set(read.sortedBy { trackers.indexOf(it.of) }.said(store, err))
            }
            // As the address names them: all of them is not what a page shows by itself when it leaves one out (product R48).
            call.seeOther(keeping(call.request.queryParameters.getAll("tracker").orEmpty().let { asked -> names.filter { it in asked } }, call.request.queryParameters["back"]?.takeIf { it in REFRESH_PAGES || RELEASE_PAGE.matches(it) } ?: "/to-do"))
        }
        post("/refresh/history") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            history.ask()?.let(notice::set)
            call.seeOther(keeping(call.keptTrackers(names)))
        }
    }
    monitor.subscribe(ApplicationStopped) { history.close() }
}

/** The time of the last refresh of [delivery]'s project in the machine's time zone, `null` when there was none. */
internal fun LocalStore.refreshTime(delivery: DeliveryTrackerSettings): String? =
    refreshedAt(delivery.apiUrl, delivery.project)?.let(::localTime)

/** [instant] as a page shows a time: `yyyy-MM-dd HH:mm` in the machine's time zone. */
internal fun localTime(instant: Instant): String = instant.atZone(ZoneId.systemDefault()).format(REFRESH_TIME)

/** The day of [instant] in the machine's time zone. */
internal fun dayOf(instant: Instant): java.time.LocalDate = instant.atZone(ZoneId.systemDefault()).toLocalDate()

/** The refresh line, the end of the line under a title (work-queues R25): the time of the last refresh, then how far the [reading] of the history is (storage R30), or how far the first [reading] is (storage R38), or that there was none. */
internal fun P.refreshed(refreshedAt: String?, reading: String? = null) {
    +" · "
    if (refreshedAt == null) {
        +(reading ?: message("refresh.never"))
    } else {
        +message("refresh.last")
        +" "
        span("mono") { +refreshedAt }
        reading?.let { +" · $it" }
    }
}

/** The "Refresh" button beside a title (work-queues R25), a text button whose form returns to [back], with the trackers that its filter has [kept] (product R43). */
internal fun FlowContent.refreshButton(back: String, kept: List<String>) = form(action = "/refresh?${(listOf("back" to back) + kept.map { "tracker" to it }).formUrlEncode()}", method = FormMethod.post) {
    id = "refresh"
    button(type = ButtonType.submit, classes = TEXT_BUTTON) { +message("refresh.button") }
}

/** The days after which the history of the tracker is to read again (storage R26). */
internal const val HISTORY_STALE_DAYS = 30

/**
 * What the page of the milestones says of the history of the tracker on [today] (storage R26): how the reading that runs or waits [stands],
 * with what stopped it for who [mayRefresh], how far one of an earlier start was [cut], or when it was read, and whether to read it again.
 */
internal fun historySentence(readAt: Instant?, cut: CutReading?, stands: Standing?, mayRefresh: Boolean, today: java.time.LocalDate): String {
    val days = readAt?.let { java.time.temporal.ChronoUnit.DAYS.between(dayOf(it), today) }
    return when {
        stands?.queued == true -> message("backfill.turn")
        stands?.until != null && stands.error == null -> message("backfill.sparing", stands.read, stands.items, localTime(stands.until))
        stands?.until != null -> message("backfill.resting", stands.read, stands.items, localTime(stands.until)) + stands.error?.takeIf { mayRefresh }?.let { " " + message("backfill.why", it) }.orEmpty()
        stands != null -> message("backfill.reading", stands.read, stands.items, stands.seconds?.let { message("backfill.left", spell(it)) }.orEmpty())
        cut != null -> message("backfill.unfinished", cut.read, cut.items)
        readAt == null || days == null -> message("backfill.never")
        days >= HISTORY_STALE_DAYS -> message("backfill.stale", localTime(readAt), days)
        else -> message("backfill.last", localTime(readAt))
    }
}

/** "Read the history", among the buttons of the page of the milestones (storage R26), whose filter has [kept] some trackers (product R43). */
internal fun FlowContent.historyButton(kept: List<String>) = form(action = keeping(kept, "/refresh/history"), method = FormMethod.post) {
    id = "read-history"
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
