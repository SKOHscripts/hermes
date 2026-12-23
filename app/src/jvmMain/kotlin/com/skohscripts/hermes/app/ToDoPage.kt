package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.Throughput
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.teamThroughput
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.queues.InitiativePlan
import com.skohscripts.hermes.core.queues.InitiativeRow
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.ReleasePlan
import com.skohscripts.hermes.core.queues.initiativePlan
import com.skohscripts.hermes.core.queues.normalizeInitiatives
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.queues.queueRules
import com.skohscripts.hermes.core.queues.releasePlan
import com.skohscripts.hermes.core.themes.ThemeRules
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate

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

/** What the "To do" page shows (work-queues R22 to R32, R38, R39). */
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
    /** The open items by release and the throughput their load is compared with (R38, R39); `null` with the plan. */
    val releases: ReleasePlan? = null,
    val throughput: Throughput? = null,
    /** The cached items as the planner sees them, by number, for the lines of the view by release (R39). */
    val planned: Map<Long, PlanItem> = emptyMap(),
)

/** The rows of the initiatives form in the order of their ranks; a rank that is no whole number counts as its position (work-queues R31). */
internal fun orderedRows(ranks: List<String>, names: List<String>, themes: List<String>, weights: List<String>): List<InitiativeRow> =
    names.indices
        .map { index -> (ranks.getOrNull(index)?.trim()?.toIntOrNull() ?: (index + 1)) to InitiativeRow(names[index], themes.getOrNull(index).orEmpty().split(',', ';'), weights.getOrNull(index)) }
        .sortedBy { it.first }
        .map { it.second }

/**
 * The routes of the "To do" page (work-queues R22 to R34): the plan of the cached work items of [profile]'s project
 * and its settings kept in [store]; [notice] is what the last refresh said.
 */
internal fun Application.toDoPage(profile: Profile, store: LocalStore, notice: Notice, today: () -> LocalDate = LocalDate::now) {
    val delivery = profile.deliveryTracker
    val settings = ToDoSettings(store, delivery.apiUrl, delivery.project)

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
        val separator = dependencies?.themes?.separator ?: ":"
        // The throughput of the forecast, over the whole cache (forecast R2).
        val throughput = if (planned == null) null else teamThroughput(flowItems(cached, dependencies!!.workflowStates), dependencies.nearFinalStates, day)
        return ToDoModel(
            profile = profile,
            projectLine = message("page.projectLine", delivery.project, Url(delivery.apiUrl).host),
            lacks = listOfNotNull("dependencies".takeIf { dependencies == null }, "workQueues".takeIf { queues == null }),
            refreshedAt = store.refreshTime(delivery),
            notice = notice.take(),
            today = day,
            keptLimit = keptLimit,
            limit = limit,
            initiatives = initiatives,
            otherWeight = otherWeight,
            knownThemes = planned.orEmpty().flatMap { it.themes }.distinct().sorted(),
            plan = planned?.let {
                initiativePlan(it, queueRules(dependencies!!, queues!!), initiatives, day, separator, otherWeight, limit, DUE_SOON_DAYS)
            },
            items = cached.associateBy { it.number },
            releases = planned?.let {
                releasePlan(it, ThemeRules(separator, dependencies!!.workflowStates, dependencies.nearFinalStates, dependencies.blockedLabel), throughput!!.perWeek, day)
            },
            throughput = throughput,
            planned = planned.orEmpty().associateBy { it.id },
        )
    }

    routing {
        get("/to-do") {
            val oneOff = call.request.queryParameters["limit"]?.toIntOrNull()?.takeIf { it >= 0 }
            val model = withContext(Dispatchers.IO) { model(oneOff) }
            call.respondHtml { toDoView(model, call.viewer) }
        }
        post("/to-do/limit") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val limit = call.receiveParameters()["limit"]?.trim()?.toIntOrNull()?.takeIf { it >= 0 }
            if (limit != null) withContext(Dispatchers.IO) { settings.queueLimit = limit }
            call.seeOther("/to-do")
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
            call.seeOther("/to-do")
        }
    }
}
