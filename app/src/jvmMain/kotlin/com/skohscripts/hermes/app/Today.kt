package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.backlogHygiene
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.history.historyRuns
import com.skohscripts.hermes.core.links.LinkFilters
import com.skohscripts.hermes.core.links.NOT_RATED
import com.skohscripts.hermes.core.links.dashboardRows
import com.skohscripts.hermes.core.links.linkRow
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.asksForState
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.server.application.ApplicationCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.dl
import kotlinx.html.h2
import kotlinx.html.p
import kotlinx.html.section
import java.time.Instant
import java.time.LocalDate

/** The releases that a figure names (skeleton R36). */
private const val RELEASES_NAMED = 3

/**
 * What a card of the home page says (skeleton R35): the figure [value] over its [name], or the sentence [name] alone when there is
 * nothing to count. It is for who may read [page], the page of the navigation that [href] is on (R37).
 */
internal class TodayLine(val page: String, val name: String, val value: String? = null, val href: String = page, val note: String? = null, val tone: String? = null)

/** A card of the home page (skeleton R35): the [heading] of the navigation, its [lines], and the [fact] of the first insight. */
internal class TodayCard(val heading: String, val lines: List<TodayLine>, val fact: (FlowOrPhrasingContent.() -> Unit)? = null)

/** What the work items give, whoever asks (skeleton R38): the lines of two cards, the [closed] work items of the tracker of "Links", and what "To do" says when none [bearsNoState]. */
private class Counted(val workItems: List<TodayLine>, val releases: List<TodayLine>, val closed: Set<Long>, val bearsNoState: String?)

/**
 * The figures of the home page (skeleton R35 to R38), those of the pages that they lead to: over the [trackers] of the product, the
 * links of [sync] and the [insights]. What they count in the work items is kept until the cache of [store], the settings of "To do" or
 * the day changes.
 */
internal class Today(val trackers: List<Reached>, private val store: LocalStore, private val sync: LinkSync, private val insights: Insights, private val err: (String) -> Unit, private val today: () -> LocalDate = LocalDate::now) {
    private val counting = Mutex()
    private var kept: Pair<List<Any?>, Counted>? = null

    private fun covering(part: Part) = trackers.filter { part in it.profile.deliveryTracker.parts }

    /** When the last refresh of the tracker [one] was, as the line under the title says it (skeleton R11). */
    suspend fun refreshedAt(one: Reached): String? = withContext(Dispatchers.IO) { store.refreshTime(one.profile.deliveryTracker) }

    /** The trackers that were read long before the others (product R10). */
    suspend fun oldReadings(): List<String> = withContext(Dispatchers.IO) { store.oldReadings(trackers) }

    /** Counts the work items again when the cache, the history that weighs what remains, the settings of "To do" or the day has changed since. */
    suspend fun count() {
        counted()
    }

    private suspend fun counted(): Counted = counting.withLock {
        val day = today()
        // Read before the cache: a change that comes in between is seen the next time.
        val asked = listOf(store.changes, day) + withContext(Dispatchers.IO) {
            trackers.flatMap { one ->
                val (address, project) = one.profile.deliveryTracker.let { it.apiUrl to it.project }
                // The settings of "To do" too: what waits is placed against the lines that its queues show (work-queues R17).
                ToDoSettings(store, address, project).let { listOf(store.historyReadAt(address, project), it.queueLimit, it.otherWeight, it.initiatives) }
            }
        }
        kept?.takeIf { it.first == asked }?.second ?: withContext(Dispatchers.Default) { counted(day) }.also { kept = asked to it }
    }

    private suspend fun counted(day: LocalDate): Counted {
        val (cached, links) = withContext(Dispatchers.IO) { trackers.associateWith { store.workItemsOf(it) }.let { it to store.linksOf(trackers, it) } }
        val plans = covering(Part.QUEUES).map { toDoModel(it, cached.getValue(it), links[it], store, null, "$day") }.filter { it.plan.total > 0 }

        /** The line of what the [blocks] of "To do" of each of the [models] count, by their anchor: on the only block that has some. */
        fun toDo(key: String, models: List<ToDoModel>, blocks: (ToDoModel) -> List<Pair<String, Int>>): TodayLine? {
            if (models.isEmpty()) return null
            val some = models.flatMap { model -> blocks(model).filter { it.second > 0 }.map { model.of.place(it.first) to it.second } }
            return line("/to-do", key, some.sumOf { it.second }, some.singleOrNull()?.let { "/to-do#${it.first}" } ?: "/to-do")
        }
        fun inQueue(model: ToDoModel, queue: Queue) = queueAnchor(queue) to model.plan.queues.filter { it.queue == queue }.sumOf { it.count }
        fun queue(key: String, models: List<ToDoModel>, queue: Queue) = toDo(key, models) { listOf(inQueue(it, queue)) }
        fun held(model: ToDoModel) = listOf(WAITING_ANCHOR to model.plan.waitingCount, inQueue(model, Queue.AFTER_UNBLOCKING))

        val backlog = covering(Part.BACKLOG)
        val open = backlog.sumOf { one -> cached.getValue(one).count { it.state == WorkItemState.OPEN } }
        val criteria = backlog.withCriteria()
        val categorised = when {
            open == 0 -> null
            criteria.isNotEmpty() -> line("/categorisation", "toCategorise", criteria.entries.sumOf { (one, own) -> toCategorise(one, own, cached.getValue(one), "$day") })
            else -> queue("withoutState", plans.filter { it.of.profile.asksForState && !it.bearsNoState }, Queue.TO_QUALIFY) ?: run {
                val days = trackers.first().profile.backlog.staleDays
                line("/work-items", "stale", backlog.sumOf { backlogHygiene(cached.getValue(it), "$day", days).staleCount }, "/work-items#hygiene", days)
            }
        }
        val workItems = listOfNotNull(
            queue("toStart", plans.filter { it.saysWhatIsReady }, Queue.NEXT_TO_START) ?: line("/work-items", "open", open).takeIf { backlog.any { cached.getValue(it).isNotEmpty() } },
            toDo("blocked", plans.filter { model -> model.of.profile.dependencies != null || held(model).any { it.second > 0 } }, ::held),
            categorised,
        )
        val releases = releases(day) { cached.getValue(it) }
        val closed = cached.getValue(trackers.linked).filter { it.state == WorkItemState.CLOSED }.map { it.number }.toSet()
        return Counted(workItems, releases, closed, plans.firstOrNull { it.of.profile.asksForState && it.bearsNoState }?.let { it.of.said(message("toDo.noStateBorne", it.plan.total)) })
    }

    /** The figure [key] of that [count], or its sentence for none (skeleton R35), over the last [days] when it says a number of days. */
    private fun line(page: String, key: String, count: Int, href: String = page, days: Int? = null) = when {
        count > 0 -> TodayLine(page, message("today.$key", days ?: count), "$count", href)
        days == null -> TodayLine(page, message("today.$key.none"))
        else -> TodayLine(page, message("today.$key.none", days))
    }

    /** The releases that are late or at risk, and the next due date (skeleton R36), as "Releases" has them on that [day]. */
    private suspend fun releases(day: LocalDate, items: (Reached) -> List<WorkItem>): List<TodayLine> {
        val now = kotlinx.datetime.LocalDate.parse("$day")
        val dated = covering(Part.RELEASES).flatMap { one ->
            val delivery = one.profile.deliveryTracker
            val (milestones, durations, readAt) = withContext(Dispatchers.IO) { Triple(store.milestones(delivery.apiUrl, delivery.project), store.stateDurations(delivery.apiUrl, delivery.project), store.historyReadAt(delivery.apiUrl, delivery.project)) }
            releases(one.profile, items(one), milestones, now, durations, historyRead = readAt != null).rows
                .filter { it.dueDate != null && it.remaining > 0 && it.milestone?.open != false }.map { one to it }
        }
        if (dated.isEmpty()) return emptyList()
        fun at(risk: Risk, key: String): TodayLine? {
            val those = dated.filter { (_, row) -> row.risk == risk }.ifEmpty { return null }
            val names = those.take(RELEASES_NAMED).joinToString(", ") { (one, row) -> one.named(row.release) } + if (those.size > RELEASES_NAMED) "…" else ""
            return TodayLine("/milestones", message(key, those.size), "${those.size}", those.singleOrNull()?.let { (one, row) -> releaseAddress(row.release, one.name) } ?: "/milestones", names)
        }
        val risks = listOfNotNull(at(Risk.OVERDUE, "today.late"), at(Risk.AT_RISK, "today.atRisk"))
        val next = dated.filter { (_, row) -> row.dueDate!! >= now }.minWithOrNull(compareBy({ (_, row) -> row.dueDate }, { (_, row) -> row.release }))?.let { (one, row) ->
            TodayLine("/milestones", message("today.nextDue", one.named(row.release)), "${row.dueDate}", releaseAddress(row.release, one.name), projected(row, now))
        }
        return risks.ifEmpty { listOf(TodayLine("/milestones", message("today.late.none"))) } + listOfNotNull(next)
    }

    /** When the release of [row] should end, never without the chance that its page gives (forecast R34). */
    private fun projected(row: Readiness, now: kotlinx.datetime.LocalDate) = listOfNotNull(
        "${message("dashboard.figure.projectedEnd")}${colon()}${projectedText(row, now)}",
        row.onTimeChance?.let { "${message("dashboard.figure.chance", "${row.dueDate}")}${colon()}${message("readiness.percent", "$it")}" },
    ).joinToString(" · ")

    /** The card "Links" (skeleton R36), counted at each opening: neither a link, a synchronisation nor what was held back changes the cache. */
    private suspend fun links(closed: Set<Long>): List<TodayLine> = withContext(Dispatchers.IO) {
        val last = trackers.flatMap { one -> one.profile.deliveryTracker.let { store.history(it.apiUrl, it.project, HISTORY_SHOWN) } }
            .filter { it.source == "sync" }.let(::historyRuns).groupBy { Instant.parse(it.start) }.maxByOrNull { it.key }
        val held = trackers.heldBack().takeIf { blocks -> blocks.isNotEmpty() && (last == null || last.key < blocks.first().second.at) }
        val profile = trackers.linked.profile
        val rows = if (profile.requestTracker == null) emptyList() else sync.links.all().map { linkRow(it, closed, profile.stakeholders) }
        val unrated = LinkFilters(myPriorities = listOf(NOT_RATED), remainingOnly = true)
        listOfNotNull(
            held?.sumOf { (_, back) -> back.planned.size }?.takeIf { it > 0 }?.let { TodayLine("/sync", message("held.figure.total", it), "$it", HELD_PAGE, held.first().second.operation.name) },
            // Who rates nothing is not told that everything lacks a rating.
            line("/links", "unrated", dashboardRows(rows, unrated).size, LinkQuery(unrated).address).takeIf { rows.any { it.myPriority != null } },
            last?.let { (start, runs) ->
                val failed = runs.sumOf { it.count(Outcome.ERROR) }
                TodayLine("/history", message("today.lastSync"), localTime(start), note = message("history.run.failed", "$failed").takeIf { failed > 0 }, tone = "error")
            },
        )
    }

    /** What [read] gives, or [otherwise] when it cannot be read: the page is there without it (skeleton R38). */
    private suspend fun <T> orElse(otherwise: T, read: suspend () -> T): T = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        err("today: ${e.message ?: e}")
        otherwise
    }

    /** The cards that the viewer of [call] may read (skeleton R35, R37), and the sentence of "To do" when no open work item bears a state of the profile. */
    suspend fun cards(call: ApplicationCall): Pair<List<TodayCard>, String?> {
        val viewer = call.viewer
        val pages = pagesFor(viewer).map { it.first }.filter(viewer::mayRead).toSet()
        val counted = orElse(null) { counted() }
        val seen = orElse(null) { insights.seen(call, store) }
        val cards = listOf(
            TodayCard("nav.heading.workItems", counted?.workItems.orEmpty() + listOfNotNull(seen?.let { (count) -> line(INSIGHTS_PAGE, "seen", count) }), seen?.second),
            TodayCard("nav.heading.releases", counted?.releases.orEmpty()),
            TodayCard("nav.heading.links", orElse(emptyList()) { links(counted?.closed.orEmpty()) }),
        ).map { card -> TodayCard(card.heading, card.lines.filter { it.page in pages }, card.fact) }
        return cards.filter { it.lines.isNotEmpty() } to counted?.bearsNoState?.takeIf { "/to-do" in pages }
    }
}

/** A [card] of the home page (skeleton R35): its figures, what they do not count said in words, then the first insight. */
internal fun FlowContent.todayCard(card: TodayCard) = section("card today") {
    h2 { +message(card.heading) }
    val (figures, sentences) = card.lines.partition { it.value != null }
    if (figures.isNotEmpty()) dl("figures") { for (one in figures) figure(one.name, one.value!!, one.note, one.tone.takeIf { one.note != null }, one.href) }
    if (sentences.isNotEmpty()) p { +sentences.joinToString(" ") { it.name } }
    card.fact?.let { p { it() } }
}
