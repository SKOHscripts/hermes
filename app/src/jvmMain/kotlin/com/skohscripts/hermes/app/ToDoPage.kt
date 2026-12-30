package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.Throughput
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.teamThroughput
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.SubjectSource
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.product.numberOf
import com.skohscripts.hermes.core.product.onCommonScale
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.product.subjectsBorne
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.WorkQueueSettings
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.queues.InitiativePlan
import com.skohscripts.hermes.core.queues.InitiativeRow
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.PlanSource
import com.skohscripts.hermes.core.queues.ReleasePlan
import com.skohscripts.hermes.core.queues.TakenItem
import com.skohscripts.hermes.core.queues.initiativePlan
import com.skohscripts.hermes.core.queues.normalizeInitiatives
import com.skohscripts.hermes.core.queues.ofTaken
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.queues.queueRules
import com.skohscripts.hermes.core.queues.releasePlan
import com.skohscripts.hermes.core.queues.takenItems
import com.skohscripts.hermes.core.themes.ThemeRules
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate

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

/** What the "To do" page shows of the tracker [of] (work-queues R22 to R32, R38, R39, product R43). */
internal class ToDoModel(
    val of: Reached,
    /** What its profile says of the workflow, with the default of each key that it leaves out (R23). */
    val dependencies: DependencySettings,
    val queues: WorkQueueSettings,
    val refreshedAt: String?,
    val keptLimit: Int,
    val limit: Int,
    val initiatives: List<Initiative>,
    val otherWeight: Int,
    val knownThemes: List<String>,
    /** What its labels say of the subjects of the product (product R27), which an initiative may take (R45). */
    val subjects: SubjectSource,
    /** What the list takes of it (product R45), and how many of its work items are open. */
    val source: PlanSource,
    val total: Int,
    val items: Map<Long, WorkItem>,
    /** The open items by release and the throughput their load is compared with (R38, R39). */
    val releases: ReleasePlan,
    val throughput: Throughput,
    /** The cached items as the planner sees them, by number, for the lines of the view by release (R39). */
    val planned: Map<Long, PlanItem>,
    /** Those that a person confirmed as the same work, by number, itself included (product R25). */
    val same: Map<Long, List<FarItem>> = emptyMap(),
    /** The time that remains of its work items (machine-learning R20), `null` when nothing learned shows. */
    val times: Times? = null,
    /** What a person took of it, by number, when its parts leave the rest out of "To do" (R43); `null` for a tracker that is there whole. */
    val taken: Map<Long, TakenItem>? = null,
    /** The requests that its open work items wait for and that HERMES read whole, by number (R28). */
    val requests: Map<Long, Pair<ItemRef, WorkItem>> = emptyMap(),
)

/**
 * The list of "To do" on that [day]: the plan of the [models] together, each work item in the words of its tracker (product R45). With one
 * of them it is the plan of that tracker alone, and the key of a work item is its number. The [words] say before when what it waits for
 * in other trackers will probably not be closed (machine-learning R71).
 */
internal class OneList(val models: List<ToDoModel>, day: String, val words: Map<ItemRef, ItemWord> = emptyMap()) {
    val several = models.size > 1

    /** The subjects of a work item are read only when an initiative of the list names one. */
    private val bySubject = models.any { model -> model.initiatives.any { it.subjects.isNotEmpty() } }
    private val sources = onCommonScale(
        models.map { model ->
            val items = if (bySubject) model.source.items.map { it.copy(subjects = subjectsBorne(model.subjects, model.items.getValue(it.id))) } else model.source.items
            // An initiative is that of its tracker, which its name says beside those of the others.
            model.source.copy(items = items, initiatives = if (several) model.initiatives.map { it.copy(name = model.of.named(it.name)) } else model.initiatives)
        },
    )
    private val planned = sources.flatMap { it.items }.associateBy { it.id }
    val plan: InitiativePlan = initiativePlan(sources, day)

    /** The tracker of the work item that [key] stands for in the plan. */
    fun of(key: Long): ToDoModel = models[placeOf(key)]

    /** The place of each open work item in the whole list, when no limit cuts it: what waits comes after what can start, and what a label leaves out of the list has none. */
    val places: Map<ItemRef, Int> by lazy {
        (plan.queues.flatMap { queue -> queue.lines.map { it.line.item } } + plan.waiting.flatMap { it.group.items }).distinct().withIndex().associate { (place, key) -> of(key).of.ref(numberOf(key)) to place }
    }

    /** The time until each line in progress leaves its state (machine-learning R20). */
    val remaining: Map<Long, ItemTime> by lazy {
        plan.queues.filterNot { it.queue.notStarted }.flatMap { it.lines }.map { it.line.item }.mapNotNull { key ->
            of(key).let { it.times?.leaving(it.items.getValue(numberOf(key))) }?.takeUnless { it.by.refused }?.let { key to it }
        }.toMap()
    }

    /** Those of the [others] that the work item [key] waits for. */
    fun waitsFor(key: Long, others: List<Long>): List<Long> = planned.getValue(key).blockedBy.filter { it != key && it in others }
}

/** The list of those of the [models] that have an open work item (product R45); `null` when none has. */
internal fun oneList(models: List<ToDoModel>, day: String, words: Map<ItemRef, ItemWord> = emptyMap()): OneList? = models.filter { it.total > 0 }.ifEmpty { null }?.let { OneList(it, day, words) }

/** Before when each of the work items [read] and of the requests that those of the [models] wait for will probably not be closed (machine-learning R71), by what was learned of each tracker, [times]. */
private fun wordsOf(read: Map<Reached, List<WorkItem>>, models: List<ToDoModel>, times: (Reached) -> Times?): Map<ItemRef, ItemWord> {
    val waited = models.flatMap { it.planned.values }.filter { it.open }.flatMap { it.blockedElsewhere }.mapNotNull { it.ref }.toSet()
    val requests = models.flatMap { it.requests.values }.toMap()
    return read.filterKeys { one -> (waited + requests.keys).any { it.tracker == one.name } }.flatMap { (one, items) ->
        val learned = times(one) ?: return@flatMap emptyList()
        (items.filter { one.ref(it.number) in waited } + requests.filterKeys { it.tracker == one.name }.values).mapNotNull { item -> learned.word(item)?.takeIf { it.trial.holds }?.let { one.ref(item.number) to it } }
    }.toMap()
}

/**
 * The "To do" page of [today]: the trackers [shown], those of its [names] that the filter has [kept] (product R43), with their [list], the names
 * of those that are [notHere] (product R48), those that were read long before the others ([old], product R10), the [notice] of the last
 * action, the trackers that HERMES was [reading] by itself (storage R29), and what was [taken] from the trackers of the names that it is [takenFrom] (R43).
 */
internal class ToDo(
    val shown: List<ToDoModel>, val list: OneList?, val names: List<String>, val kept: List<String>, val notHere: List<String>, val old: List<String>, val notice: Said?,
    val reading: List<Reached>, val today: String, val taken: Taken, val takenFrom: List<String?>,
)

/** The rows of the initiatives form in the order of their ranks; a rank that is no whole number counts as its position (work-queues R31). A form without [subjects] has none (product R45). */
internal fun orderedRows(ranks: List<String>, names: List<String>, themes: List<String>, weights: List<String>, subjects: List<String> = emptyList()): List<InitiativeRow> =
    names.indices
        .map { index -> (ranks.getOrNull(index)?.trim()?.toIntOrNull() ?: (index + 1)) to InitiativeRow(names[index], themes.getOrNull(index).orEmpty().split(',', ';'), weights.getOrNull(index), subjects.getOrNull(index).orEmpty().split(',', ';')) }
        .sortedBy { it.first }
        .map { it.second }

/**
 * What "To do" shows of the [cached] work items of the tracker [of] on that [day], with their [links] to other projects (product R18) and its settings
 * kept in [store]; [oneOffLimit] takes the place of its limit (work-queues R30), and [times] is what was learned of them (machine-learning R20).
 * Of a tracker whose work items are [taken] one by one, it has these alone, and none of its settings (R43). [requests] reads those of these numbers (R28).
 */
internal fun toDoModel(
    of: Reached, cached: List<WorkItem>, links: TrackerLinks?, store: LocalStore, oneOffLimit: Int?, day: String, times: Times? = null, taken: Map<Long, TakenItem>? = null,
    requests: (Set<Long>) -> Map<Long, Pair<ItemRef, WorkItem>> = { emptyMap() },
): ToDoModel {
    val profile = of.profile
    val delivery = profile.deliveryTracker
    val settings = ToDoSettings(store, delivery.apiUrl, delivery.project)
    val dependencies = profile.dependencies ?: DependencySettings()
    val queues = profile.workQueues ?: WorkQueueSettings()
    val keptLimit = settings.queueLimit
    val limit = oneOffLimit ?: keptLimit
    val initiatives = if (taken == null) settings.initiatives else emptyList()
    val otherWeight = if (taken == null) settings.otherWeight else 0
    val planned = if (taken == null) planItems(cached, dependencies, queues, delivery.workItemLink, requestLink = profile.requestLink, links = links)
    else takenItems(cached, taken.keys, dependencies, queues, delivery.workItemLink, profile.requestLink, links)
    val separator = dependencies.themes?.separator ?: ":"
    // The throughput of the forecast, over the whole cache (forecast R2); that of another team is not looked for.
    val throughput = teamThroughput(flowItems(if (taken == null) cached else emptyList(), dependencies.workflowStates), dependencies.nearFinalStates, day, profile.forecast.throughputWeeks)
    return ToDoModel(
        of = of,
        dependencies = dependencies,
        queues = queues,
        refreshedAt = store.refreshTime(delivery),
        keptLimit = keptLimit,
        limit = limit,
        initiatives = initiatives,
        otherWeight = otherWeight,
        knownThemes = planned.flatMap { it.themes }.distinct().sorted(),
        subjects = SubjectSource(cached, dependencies.themes, store.subjectLabels(of)),
        source = PlanSource(planned, queueRules(dependencies, queues).let { if (taken == null) it else it.ofTaken() }, separator, initiatives, otherWeight, limit, of.name, profile.priorityRanks, took = taken != null),
        total = planned.count { it.open },
        items = cached.associateBy { it.number },
        releases = releasePlan(planned, ThemeRules(separator, dependencies.workflowStates, dependencies.nearFinalStates, dependencies.blockedLabel), throughput.perWeek, day),
        throughput = throughput,
        planned = planned.associateBy { it.id },
        same = links?.same.orEmpty(),
        times = times,
        taken = taken,
        // The texts of the tracker of the requests name no other one.
        requests = if (delivery.followed) emptyMap() else requests(planned.filter { it.open }.flatMap { it.requestBlockers }.toSet()),
    )
}

/**
 * What "To do" shows of each tracker of those [cached]: all of it when its parts hold it, else what was [taken] from it, with the limit of
 * the others, 10 lines when there is none (R43). The rest is as [toDoModel] takes it.
 */
internal fun toDoModels(
    cached: Map<Reached, List<WorkItem>>, taken: Taken, links: Map<Reached, TrackerLinks>, store: LocalStore, oneOffLimit: Int?, day: String, times: (Reached) -> Times? = { null },
    requests: (Set<Long>) -> Map<Long, Pair<ItemRef, WorkItem>> = { emptyMap() },
): List<ToDoModel> {
    val whole = cached.filterKeys { !it.takenOnly }.mapValues { (one, items) -> toDoModel(one, items, links[one], store, oneOffLimit, day, times(one), requests = requests) }
    val limit = oneOffLimit ?: whole.values.map { it.limit }.let { limits -> if (0 in limits) 0 else limits.maxOrNull() } ?: 10
    return cached.map { (one, items) -> whole[one] ?: toDoModel(one, items, links[one], store, limit, day, times(one), taken.here.getValue(one), requests) }
}

/**
 * The routes of the "To do" page (work-queues R22 to R34): the list of the [trackers] whose parts hold it (product R43, R45, R48), the
 * names of the others being [notHere], and their settings, kept in [store]; [notice] is what the last action said.
 */
internal fun Application.toDoPage(trackers: List<Reached>, store: LocalStore, notice: Notice, notHere: List<String> = emptyList(), insights: Insights? = null, today: () -> LocalDate = LocalDate::now) {
    val covered = trackers.filter { !it.takenOnly }
    val takenFrom = trackers.filter { it.takenOnly }.map { it.name }
    val every = trackers.mapNotNull { it.name }
    routing {
        get("/to-do") {
            // Asked before the cache is read: a reading that ends in between is in the page (storage R29).
            val reading = covered.filter { call.viewer?.reading?.invoke(it) == true }
            val oneOff = call.request.queryParameters["limit"]?.toIntOrNull()?.takeIf { it >= 0 }
            val day = today().toString()
            val page = withContext(Dispatchers.IO) {
                val taken = store.taken(trackers)
                val here = taken.shown(trackers)
                val names = here.mapNotNull { it.name }
                val kept = call.keptTrackers(names)
                val cached = here.filter { it.keptBy(kept) }.associateWith { taken.items(it, store) }
                // Read once for the links and for the words: a followed tracker may be long.
                val read = trackers.associateWith { cached[it] ?: taken.items(it, store) }
                val links = store.linksOf(trackers, read)
                val timesOf = { one: Reached -> times(one, call.viewer, kotlinx.datetime.LocalDate.parse(day)) }
                val shown = toDoModels(cached, taken, links, store, oneOff, day, timesOf) { store.requestsOf(trackers, it) }
                val words = wordsOf(read, shown, timesOf)
                // Said once, to somebody who may take another one (R43).
                if (call.writes) for (one in taken.left) if (one.why == Departure.CLOSED) store.giveBack(one.taken.item)
                ToDo(
                    shown, oneList(shown, day, words), names, kept, notHere - here.map { it.profile.deliveryTracker.name }.toSet(), store.oldReadings(shown.map { it.of }), notice.take(), reading, day,
                    taken, takenFrom,
                )
            }
            page.list?.let { list ->
                list.remaining.entries.groupBy({ list.of(it.key).of }) { it.value }.forEach { (of, times) -> of.showed(times) }
                for (one in trackers) one.said(list.words.filterKeys { it.tracker == one.name }.values)
            }
            val rows = page.shown.map { it.of.name }.toSet()
            // A release that ends before the one that waits is for "Releases", and what is counted over many work items for the pages of the product (insights § Where an insight is shown).
            val block = insights.block(call, store) { insight -> insight.ofWorkItems && !insight.ofReleases && insight.trackers.any { it in rows } }
            call.respondHtml { toDoView(page, call.viewer, block, call.writes) }
        }
        for (one in covered) settingRoutes(one, every, store)
        takenRoute(trackers, store, notice, today)
    }
}

/** The two forms of the page for the tracker [of] (work-queues R30, R31), which change its settings in [store] only; [names] are those of the filter of the page, which the answer returns to (product R4, R43). */
private fun Route.settingRoutes(of: Reached, names: List<String>, store: LocalStore) {
    val settings = of.profile.deliveryTracker.let { ToDoSettings(store, it.apiUrl, it.project) }
    post(of.at("/to-do/limit")) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        val limit = call.receiveParameters()["limit"]?.trim()?.toIntOrNull()?.takeIf { it >= 0 }
        if (limit != null) withContext(Dispatchers.IO) { settings.queueLimit = limit }
        call.seeOther(keeping(call.keptTrackers(names), "/to-do"))
    }
    post(of.at("/to-do/initiatives")) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        val form = call.receiveParameters()
        val rows = orderedRows(form.getAll("rank").orEmpty(), form.getAll("name").orEmpty(), form.getAll("themes").orEmpty(), form.getAll("weight").orEmpty(), form.getAll("subjects").orEmpty())
        val other = form["otherWeight"]?.trim().orEmpty()
        withContext(Dispatchers.IO) {
            settings.initiatives = normalizeInitiatives(rows, of.profile.dependencies?.themes?.prefix.orEmpty())
            settings.otherWeight = if (other.isEmpty()) 0 else other.toIntOrNull()?.coerceAtLeast(0) ?: 1
        }
        call.seeOther(keeping(call.keptTrackers(names), "/to-do"))
    }
}
