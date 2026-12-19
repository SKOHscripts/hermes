package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.queues.InitiativePlan
import com.skohscripts.hermes.core.queues.InitiativeRow
import com.skohscripts.hermes.core.queues.initiativePlan
import com.skohscripts.hermes.core.queues.normalizeInitiatives
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.queues.queueRules
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.header
import io.ktor.server.request.host
import io.ktor.server.request.port
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicReference

private val REFRESH_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** The window of "due soon", in days, until it is a setting (work-queues § Out of scope). */
internal const val DUE_SOON_DAYS = 30

/** The three settings of the "To do" page, kept per project in the store (work-queues § Business rules). */
internal class ToDoSettings(private val store: LocalStore, private val tracker: String, private val project: String) {
    var queueLimit: Int
        get() = store.setting(tracker, project, "toDo.queueLimit")?.toIntOrNull()?.takeIf { it >= 0 } ?: 10
        set(value) = store.saveSetting(tracker, project, "toDo.queueLimit", "$value")

    var otherWeight: Int
        get() = store.setting(tracker, project, "toDo.otherWeight")?.toIntOrNull()?.takeIf { it >= 0 } ?: 1
        set(value) = store.saveSetting(tracker, project, "toDo.otherWeight", "$value")

    var initiatives: List<Initiative>
        // A kept value that cannot be read counts as not set.
        get() = store.setting(tracker, project, "toDo.initiatives")?.let { runCatching { Json.decodeFromString<List<Initiative>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.saveSetting(tracker, project, "toDo.initiatives", Json.encodeToString(value))
}

/** What the "To do" page shows (work-queues R22 to R32). */
internal class ToDoModel(
    val profile: Profile,
    val projectLine: String,
    /** The objects of the profile that the plan needs and does not find (R23). */
    val lacks: List<String>,
    val refreshedAt: String?,
    val notice: String?,
    val today: String,
    val keptLimit: Int,
    val limit: Int,
    val initiatives: List<Initiative>,
    val otherWeight: Int,
    val knownThemes: List<String>,
    val plan: InitiativePlan?,
    val items: Map<Long, WorkItem>,
)

/** The rows of the initiatives form in the order of their ranks; a rank that is no whole number counts as its position (work-queues R31). */
internal fun orderedRows(ranks: List<String>, names: List<String>, themes: List<String>, weights: List<String>): List<InitiativeRow> =
    names.indices
        .map { index -> (ranks.getOrNull(index)?.trim()?.toIntOrNull() ?: (index + 1)) to InitiativeRow(names[index], themes.getOrNull(index).orEmpty().split(',', ';'), weights.getOrNull(index)) }
        .sortedBy { it.first }
        .map { it.second }

/**
 * The routes of the "To do" page (work-queues R22 to R34): the plan of the cached work items of [profile]'s project,
 * its settings kept in [store], and the refresh of the cache from [tracker].
 */
fun Application.toDoPage(
    profile: Profile,
    tracker: DeliveryTracker,
    store: LocalStore,
    err: (String) -> Unit,
    today: () -> LocalDate = LocalDate::now,
) {
    val delivery = profile.deliveryTracker
    val settings = ToDoSettings(store, delivery.apiUrl, delivery.project)
    val refreshing = Mutex()
    val notice = AtomicReference<String?>()

    fun model(oneOffLimit: Int?): ToDoModel {
        val cached = store.workItems(delivery.apiUrl, delivery.project)
        val dependencies = profile.dependencies
        val queues = profile.workQueues
        val keptLimit = settings.queueLimit
        val limit = oneOffLimit ?: keptLimit
        val initiatives = settings.initiatives
        val otherWeight = settings.otherWeight
        val day = today().toString()
        val planned = if (dependencies == null || queues == null) null else planItems(cached, dependencies, queues, GitLabTracker.WORK_ITEM_LINK)
        return ToDoModel(
            profile = profile,
            projectLine = message("toDo.projectLine", delivery.project, Url(delivery.apiUrl).host),
            lacks = listOfNotNull("dependencies".takeIf { dependencies == null }, "workQueues".takeIf { queues == null }),
            refreshedAt = store.refreshedAt(delivery.apiUrl, delivery.project)?.atZone(ZoneId.systemDefault())?.format(REFRESH_TIME),
            notice = notice.getAndSet(null),
            today = day,
            keptLimit = keptLimit,
            limit = limit,
            initiatives = initiatives,
            otherWeight = otherWeight,
            knownThemes = planned.orEmpty().flatMap { it.themes }.distinct().sorted(),
            plan = planned?.let {
                initiativePlan(it, queueRules(dependencies!!, queues!!), initiatives, day, dependencies.themes?.separator ?: ":", otherWeight, limit, DUE_SOON_DAYS)
            },
            items = cached.associateBy { it.number },
        )
    }

    routing {
        get("/to-do") {
            val oneOff = call.request.queryParameters["limit"]?.toIntOrNull()?.takeIf { it >= 0 }
            val model = withContext(Dispatchers.IO) { model(oneOff) }
            call.respondHtml { toDoView(model) }
        }
        post("/refresh") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            refreshing.withLock {
                try {
                    val counts = refreshCache(tracker, store, delivery)
                    notice.set(message("refresh.done", counts.items, counts.open, counts.closed, counts.pruned))
                } catch (e: TrackerException) {
                    val failed = message("refresh.failed", e.message.orEmpty())
                    err("refresh: $failed")
                    notice.set(failed)
                }
            }
            call.backToThePage()
        }
        post("/to-do/limit") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val limit = call.receiveParameters()["limit"]?.trim()?.toIntOrNull()?.takeIf { it >= 0 }
            if (limit != null) withContext(Dispatchers.IO) { settings.queueLimit = limit }
            call.backToThePage()
        }
        post("/to-do/initiatives") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val rows = orderedRows(form.getAll("rank").orEmpty(), form.getAll("name").orEmpty(), form.getAll("themes").orEmpty(), form.getAll("weight").orEmpty())
            val other = form["otherWeight"]?.trim().orEmpty()
            withContext(Dispatchers.IO) {
                settings.initiatives = normalizeInitiatives(rows, profile.dependencies?.themes?.prefix.orEmpty())
                settings.otherWeight = if (other.isEmpty()) 0 else other.toIntOrNull()?.coerceAtLeast(0) ?: 1
            }
            call.backToThePage()
        }
    }
}

private suspend fun ApplicationCall.backToThePage() {
    response.header(HttpHeaders.Location, "/to-do")
    respond(HttpStatusCode.SeeOther)
}

/**
 * Whether a form comes from a page of another site (work-queues R34): its `Origin` is not the address the request was
 * sent to, as a browser writes it, without the port for 80.
 */
private fun ApplicationCall.fromAnotherSite(): Boolean {
    val origin = request.header(HttpHeaders.Origin) ?: return false
    val host = request.host()
    val port = request.port()
    return !origin.equals(if (port == 80) "http://$host" else "http://$host:$port", ignoreCase = true)
}
