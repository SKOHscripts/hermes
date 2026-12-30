package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.DURATION_KEPT_DAYS
import com.skohscripts.hermes.core.forecast.FEWEST_STAYS
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.staysByState
import com.skohscripts.hermes.core.learning.Load
import com.skohscripts.hermes.core.learning.LoadDays
import com.skohscripts.hermes.core.learning.PUBLIC_STAYS
import com.skohscripts.hermes.core.learning.SEEN_DAYS
import com.skohscripts.hermes.core.learning.Verdict
import com.skohscripts.hermes.core.learning.lasting
import com.skohscripts.hermes.core.learning.load
import com.skohscripts.hermes.core.learning.statesOfWork
import com.skohscripts.hermes.core.learning.takenOut
import com.skohscripts.hermes.core.product.Account
import com.skohscripts.hermes.core.product.People
import com.skohscripts.hermes.core.product.isRobot
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.core.queues.queueRules
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.wip.forecast.Survival
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlin.math.round
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.br
import kotlinx.html.dl
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.ul

/** The work items that "What could wait" names for a person (machine-learning R33). */
private const val COULD_WAIT = 10

/** The messages of the time to leave a state, which the load rests on. */
private const val STAYS = "remaining.leaves"

private val List<Reached>.learning: LearningSettings get() = first().profile.learning ?: LearningSettings()

/** Whether the page "Load" has something to show (machine-learning R34): learning and the load by person are both on. */
internal val List<Reached>.loadIsOn: Boolean get() = learning.load && any { it.record?.learns == true }

/** An open work item of the tracker [of] on "Load": whether something [remains] to do on it, and the [stay] that it counts for, `null` without a figure. */
private class Assigned(val of: Reached, val item: WorkItem, val remains: Boolean, val stay: DoubleArray?)

/** What each tracker of a line holds of it (product R41): its number of open work items, and their work. */
private class PartOfLoad(val of: Reached, val open: Int, val load: Load?)

/**
 * A line of "Load" (machine-learning R33): the [name] of a person, `null` for the work without assignee, with the working days they have
 * [available]; the [open] work items, those [without] a figure, and the [load]; what [could wait][couldWait] when it does not fit.
 */
private class LoadLine(
    val name: String?, val available: Int?, val open: Int, val without: Int, val load: Load?, val parts: List<PartOfLoad>, val couldWait: List<Assigned>,
) {
    val above: Boolean get() = couldWait.isNotEmpty()
}

/**
 * The past stays that the work of the tracker [of] is drawn from (machine-learning R33): the learned ones, once [trained] and unless their gate refused
 * them, else the plain count of those of each state, [counted] with those that go on (forecast R23).
 */
private class PastStays(val of: Reached, val trained: LearnedStays?, private val counted: Map<String, List<Survival.Life>>) {
    val learned = trained?.takeUnless { it.refused }

    /** The key that lacks when the profile names no state of development: what is not started has no figure then, and the sum would say too little. */
    val key = "workQueues.stateQueues.development".takeIf { of.profile.workQueues?.stateQueues?.development.isNullOrEmpty() }

    /** How many past stays each state where somebody works gives; nothing without one that has enough of them. */
    val states: List<Pair<String, Int>> = if (key != null) emptyList() else of.workedStates().mapNotNull { state ->
        (if (learned != null) learned.curve(state.lowercase()).ended.takeIf { it > 0 } else counted[state.lowercase()]?.count { it.ended })?.let { state to it }
    }

    /** The chance that a stay in this [state], in lower case, lasts more than each number of [days]. */
    fun lasting(state: String, days: Int): DoubleArray? = when {
        states.isEmpty() -> null
        learned != null -> learned.curve(state).takeIf { it.ended > 0 }?.lasting(days)
        else -> counted[state]?.lasting(days)
    }
}

/** What the page "Load" shows: its [lines] over the [days] to come, and the past [stays] of each tracker that they are drawn from. */
private class Loads(val days: LoadDays, val lines: List<LoadLine>, val stays: List<PastStays>) {
    val drawn = stays.filter { it.states.isNotEmpty() }
}

/** The states of the profile of this tracker where somebody works on a work item (machine-learning § The load by person), the development first. */
private fun Reached.workedStates(): List<String> = profile.workQueues?.stateQueues?.let { it.development + it.controlAndMonitoring + it.toIntegrate }.orEmpty().distinctBy { it.lowercase() }

private fun LocalStore.pastStays(of: Reached, viewer: Viewer?, cached: List<WorkItem>, today: LocalDate): PastStays {
    val delivery = of.profile.deliveryTracker
    val counted = staysByState(stateDurations(delivery.apiUrl, delivery.project), flowItems(cached, of.profile.dependencies?.workflowStates.orEmpty()), today)
    return PastStays(of, learnedStays(of, viewer)?.first, counted)
}

/** The load of each person over the [trackers] on [today], for [viewer] (machine-learning R33, product R41): all that is open in each, or what a person took from it in "To do", [taken] (work-queues R43). */
private fun LocalStore.loadsOf(trackers: List<Reached>, viewer: Viewer?, today: LocalDate, taken: Taken): Loads {
    val settings = trackers.learning
    val days = LoadDays(settings.loadWeeks, today, trackers.first().profile.holidays(today))
    val cached = trackers.associateWith { taken.items(it, this) }
    val links = linksOf(trackers, cached)
    val models = trackers.map { toDoModel(it, cached.getValue(it), links[it], this, oneOffLimit = 0, "$today", taken = if (Part.LOAD in it.profile.deliveryTracker.parts) null else taken.here[it]) }
    // The stays of a state are those of all its work items, whatever the pages list of them.
    val stays = trackers.associateWith { pastStays(it, viewer, if (it.isListed) cached.getValue(it) else workItemsOf(it), today) }
    val drawn = stays.values.any { it.states.isNotEmpty() }
    val open = models.flatMap { model ->
        val rules = model.source.rules
        val lasting = mutableMapOf<String, DoubleArray?>()
        fun stay(state: String) = lasting.getOrPut(state.lowercase()) { stays.getValue(model.of).lasting(state.lowercase(), days.days) }
        model.planned.values.filter { it.open }.map { planned ->
            val item = model.items.getValue(planned.id)
            val states = statesOfWork(planned, rules)
            Assigned(model.of, item, states != null, states?.firstNotNullOfOrNull(::stay))
        }
    }
    val places = OneList(models, "$today").places
    val people = People(answersOnPeople(trackers))
    fun Assigned.accounts() = item.assignees.map { Account(of.profile.deliveryTracker.apiUrl, it) }.filterNot { it.isRobot }
    // In the order of the trackers, then of the alphabet, as the report writes them (product R75).
    val accounts = trackers.flatMap { of -> open.filter { it.of === of }.flatMap { it.accounts() }.distinct().sortedBy { it.username } }.distinct()
    val written = people.written(accounts) { it.places(trackers) }

    fun loadOf(items: List<Assigned>) = items.mapNotNull { it.stay }.let { known -> if (!drawn || known.isEmpty() && items.any { it.remains }) null else load(known, days) }
    fun line(name: String?, items: List<Assigned>): LoadLine {
        val available = name?.let { round(days.working * settings.shareOf(written.filterValues { it == name }.keys.map { one -> one.username })).toInt() }
        // What could wait first: the load and what to take out of it draw the same stays in the same order.
        val first = items.sortedWith(compareBy({ it.item.milestone != null }, { -(places[it.of.ref(it.item.number)] ?: Int.MAX_VALUE) }))
        val load = loadOf(first)
        val couldWait = if (load == null || available == null || load.middle <= available) emptyList() else
            first.filter { it.stay != null }.let { known -> known.take(takenOut(known.map { it.stay!! }, days, available)) }
        val parts = if (trackers.size < 2) emptyList() else trackers.mapNotNull { of -> items.filter { it.of === of }.ifEmpty { null }?.let { PartOfLoad(of, it.size, loadOf(it)) } }
        return LoadLine(name, available, items.size, items.count { it.remains && it.stay == null }, load, parts, couldWait)
    }

    val held = open.flatMap { one -> one.accounts().map { written.getValue(it) }.distinct().ifEmpty { listOf(null) }.map { it to one } }.groupBy({ it.first }, { it.second })
    // In the alphabetical order, never by load; the work without assignee last.
    val names = held.keys.filterNotNull().sortedWith(String.CASE_INSENSITIVE_ORDER) + listOf(null).filter { it in held }
    return Loads(days, names.map { line(it, held.getValue(it)) }, stays.values.toList())
}

/**
 * The page "Load" (machine-learning R33, R34): whether what is assigned fits in the next weeks, over those of the trackers [all] that take
 * part in it; [notHere] names the others (product R48). Nothing of it is on another page, nor kept.
 */
internal fun Application.loadPage(all: List<Reached>, store: LocalStore, notHere: List<String> = emptyList(), today: () -> java.time.LocalDate = java.time.LocalDate::now) {
    routing {
        get(LOAD_PAGE) {
            val viewer = call.viewer
            val weeks = all.learning.loadWeeks
            val taken = withContext(Dispatchers.IO) { store.taken(all) }
            val trackers = all.filter { Part.LOAD in it.profile.deliveryTracker.parts || it in taken.here }
            val loads = if (all.loadIsOn && trackers.isNotEmpty()) withContext(Dispatchers.IO) { store.loadsOf(trackers, viewer, today().toKotlinLocalDate(), taken) } else null
            call.respondHtml {
                pageHead(message("load.pageTitle"))
                page(LOAD_PAGE, viewer, WIDE) {
                    pageTitle(message("load.heading"), {
                        +message("load.question", weeks)
                        br
                        projectLines(trackers, { it })
                    })
                    notInThisPage(notHere - trackers.map { it.profile.deliveryTracker.name }.toSet())
                    when {
                        !all.loadIsOn -> off(all, viewer)
                        loads == null -> empty(message("load.none"), id = "load")
                        else -> loads(loads, trackers, weeks, viewer)
                    }
                }
            }
        }
    }
}

/** What the page says while the load by person or learning is off (machine-learning R34), with the key to turn on. */
private fun FlowContent.off(trackers: List<Reached>, viewer: Viewer?) {
    p { +message("load.holds") }
    p {
        if (trackers.learning.load) {
            // The key of the feature is there: "Features" leads here (feature-guide R2).
            id = "load"
            +"${message("load.off.learning")} "
            if (viewer.mayRead("/learning")) a(href = "/learning#switch") { +message("nav.learning") } else +message("nav.learning")
        } else {
            +message("load.off", "learning.load")
            settingLink(trackers.first().profile, "learning.load", viewer)
        }
    }
}

private fun FlowContent.loads(loads: Loads, trackers: List<Reached>, weeks: Int, viewer: Viewer?) {
    for (one in loads.stays) source(one, viewer)
    if (loads.lines.isEmpty()) return empty(message("load.none"), id = "load")
    val drawn = loads.drawn.isNotEmpty()
    dataTable(
        listOfNotNull(
            Column<LoadLine>(message("load.column.person"), Kind.MAIN) { +(it.name ?: message("load.nobody")) },
            Column<LoadLine>(message("load.column.open"), Kind.NUMBER, 2) { line ->
                +"${line.open}"
                if (drawn && line.without > 0) under { +message("load.withoutFigure", line.without) }
            },
            Column<LoadLine>(message("load.column.parts"), Kind.TEXT, 4) { line ->
                for ((place, part) in line.parts.withIndex()) {
                    if (place > 0) +" · "
                    span(MONO) { +part.of.name.orEmpty() }
                    +" ${part.load?.let { message("load.part", part.open, it.middle) } ?: message("load.part.open", part.open)}"
                }
            }.takeIf { trackers.size > 1 },
            Column<LoadLine>(message("load.column.work"), Kind.TEXT) { line ->
                +(line.load?.let { message("load.work", it.middle, it.low, it.high) } ?: NO_VALUE)
                if (line.above) {
                    +" "
                    span("chip chip-short") {
                        span {
                            attributes["aria-hidden"] = "true"
                            +"▲ "
                        }
                        +message("load.above")
                    }
                }
            }.takeIf { drawn },
            Column<LoadLine>(message("load.column.days"), Kind.NUMBER, 2) { +(it.available?.toString() ?: NO_VALUE) },
        ),
        loads.lines, message("load.caption", weeks, loads.days.working), id = "load",
    )
    if (drawn) note { +message("load.note") }
    val above = loads.lines.filter { it.above }
    if (above.isNotEmpty()) {
        h2 { +message("load.wait") }
        p(SECONDARY) { +message("load.wait.rule") }
        for (line in above) {
            h3 { +line.name.orEmpty() }
            ul {
                for (one in line.couldWait.take(COULD_WAIT)) li {
                    val ref = "${one.of.ref(one.item.number)}"
                    val form = "${one.of.workItems}/${one.item.number}/edit"
                    // No form for a tracker that HERMES only reads; and the right to read this page gives no other page.
                    span(MONO) { if (one.of.tracker.writes && viewer.mayRead(form)) a(href = form) { +ref } else linked(ref, one.item.webUrl) }
                    +" ${one.item.title} · "
                    val release = one.item.milestone
                    if (release != null && viewer.mayRead("/milestones")) releaseName(release, one.of) else +(release ?: message("load.noRelease"))
                }
                if (line.couldWait.size > COULD_WAIT) li { +message("report.others", line.couldWait.size - COULD_WAIT) }
            }
        }
    }
    if (drawn) origin(loads, viewer)
}

/** The states that give past stays, each with how many. */
private fun PastStays.said() = states.withIndex().joinToString { (place, of) -> message(if (place == 0) "load.stays" else "load.stays.more", of.second, of.first) }

/** The one line on the past stays of a tracker (machine-learning R33): marked "learned" with how often its days held (R12, R13), or counted; or why there is no figure. */
private fun FlowContent.source(stays: PastStays, viewer: Viewer?) = p(SECONDARY) {
    val by = stays.learned
    val why = when {
        stays.states.isNotEmpty() -> null
        stays.key != null -> message("load.why.states", stays.key)
        stays.trained == null -> message("load.why.waits")
        else -> message("load.why.few")
    }
    if (why == null && by != null) {
        chip(message("additions.learned"))
        +" "
        if (by.settled?.reliable == false) {
            chip(message("additions.unreliable"), "watch")
            +" "
        }
    }
    val held = by?.settled?.let { it.held to it.releases } ?: by?.trial?.takeIf { it.verdict != Verdict.PUBLIC }?.second?.let { it to 100 }
    +stays.of.said(
        when {
            why != null -> message("load.without", why)
            by == null -> message("load.counted", stays.said())
            else -> message("load.learned", stays.said(), held?.let { (days, of) -> message("load.held", days, of) } ?: message("load.held.unknown"))
        },
    )
    if (why != null) stays.key?.let { settingLink(stays.of.profile, it, viewer) }
}

/** Where the days of the page come from (machine-learning R66), for each tracker that gives them. */
private fun FlowContent.origin(loads: Loads, viewer: Viewer?) = fold("origin", message("origin.heading"), message("origin.holds")) {
    for (one in loads.drawn) {
        val by = one.learned
        h3 {
            +message("$STAYS.name")
            ofTracker(one.of.name)
        }
        dl("origin") {
            if (by != null) {
                line("method", listOf(message("load.method", SEEN_DAYS), message("remaining.trained", "${by.day}", "$FORECAST_SEED")))
                line("data", listOf("${one.said()}.", message("load.data.public", PUBLIC_STAYS)))
                line("right", listOfNotNull(worthText(STAYS, by), by.trial.scores?.takeIf { by.trial.verdict == Verdict.PROVEN }?.let { message("remaining.closer", it.closer) }, message("load.right"), message("load.right.sum")))
            } else {
                line("method", listOf(message("load.method.counted", "$FORECAST_SEED")))
                line("data", listOf("${one.said()}.", message("load.data.counted", DURATION_KEPT_DAYS, FEWEST_STAYS)))
                line("right", listOf(one.trained?.let { refusedText(STAYS, it.trial) } ?: message("load.why.waits"), message("load.right.sum")))
            }
            line("unknown", listOf(message("load.unknown")))
        }
    }
    if (viewer.mayRead(TRAINING_PAGE)) p { a(href = TRAINING_PAGE) { +message("training.heading") } }
}
