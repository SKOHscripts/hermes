package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.insights.Insight
import com.skohscripts.hermes.core.insights.InsightItem
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.LinksUnread
import com.skohscripts.hermes.core.insights.facts
import com.skohscripts.hermes.core.insights.insightItems
import com.skohscripts.hermes.core.insights.kinds
import com.skohscripts.hermes.core.insights.linksUnread
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.product.sameWorks
import com.skohscripts.hermes.core.profile.InsightSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** An insight in force: the [subject] that names it in its answers (insights R11), and the day that HERMES first saw it (R6). */
internal class Pointed(val insight: Insight, val subject: String, val since: LocalDate) {
    val kind: InsightKind get() = insight.fact.kind
}

/** What the facts say of the work items [read]: the [insights] in force, the heaviest first (insights R5), the trackers where what waits for what is [unread], each with the reason (R17), and the [links] of the others with one another (R15). */
internal class Found(val read: Int, val insights: List<Pointed>, val unread: Map<Reached, LinksUnread>, val links: Map<Reached, TrackerLinks>)

/**
 * The insights over those [trackers] of the product whose parts hold the page of the work items, where the facts come from
 * (insights R14, product R48). They are kept in memory until the cache of [store] or the day changes (insights R6).
 */
internal class Insights(private val product: List<Reached>, private val store: LocalStore, val today: () -> LocalDate = LocalDate::now) {
    val trackers: List<Reached> = product.filter { Part.BACKLOG in it.profile.deliveryTracker.parts }

    /** They belong to the product: each of its trackers has the same (insights R17). */
    val settings: InsightSettings = product.first().profile.insights
    val kinds: Set<InsightKind> = settings.kinds(trackers.size)

    /** The same work in several trackers, which K3 reads (insights K3). */
    val same = SameWorks(product, store, today)

    private val computing = Mutex()
    private var kept: Pair<Triple<Long, LocalDate, Compared?>, Found>? = null

    fun of(item: InsightItem): Reached = trackers.first { it.name == item.ref.tracker }

    /** What the facts say now: computed again when the cache or the day has changed since. */
    suspend fun current(): Found = computing.withLock {
        // Read before the cache: a change that comes in between is seen the next time.
        val asked = Triple(store.changes, today(), same.now())
        kept?.takeIf { it.first == asked }?.second ?: withContext(Dispatchers.Default) { found("${asked.second}", asked.third) }.also { kept = asked to it }
    }

    private suspend fun found(day: String, compared: Compared?): Found {
        val answers = withContext(Dispatchers.IO) { store.answersOf(product.map { it.profile }) }
        val (cached, links, unread) = withContext(Dispatchers.IO) {
            val cached = trackers.associateWith { store.workItemsOf(it) }
            Triple(cached, store.linksOf(product, cached), trackers.mapNotNull { one -> one.profile.linksUnread(store.keepsLinks(one))?.let { one to it } }.toMap())
        }
        val together = trackers.map { it.name }.toSet()
        val items = cached.flatMap { (one, items) ->
            insightItems(items, one.profile, one.name, one.profile.deliveryTracker.workItemLink, one.profile.requestLink, links[one], one !in unread, together)
        }
        val works = sameWorks(compared?.found.orEmpty(), items.associate { it.ref to it.item }, answers.apart, answers.same)
        val named = facts(items, day, settings.holdsAtLeast, kinds, works).associateBy { it.fact.kind to subjectOf(it) }
        // Until the texts are compared, a K3 that is not found is not one that left.
        val unknown = if (compared == null && same.compares) setOf(InsightKind.K3) else emptySet()
        val since = withContext(Dispatchers.IO) { store.seeInsights(named.keys, day, unknown) }
        return Found(items.size, named.map { (name, one) -> Pointed(one, name.second, LocalDate.parse(since.getValue(name))) }, unread, links)
    }

    /** Whether the last refresh read the links that the tracker of [one] holds (product R18). */
    private fun LocalStore.keepsLinks(one: Reached) = one.takesLinks && linksRead(one.profile.deliveryTracker)

    /** What names [one] from one computation to the next: its fact and the work items it is about, by the address of their tracker, which outlives the name that the profile gives it. */
    private fun subjectOf(one: Insight): String = one.about.joinToString(" ", "${one.fact} ") { item ->
        val delivery = of(item).profile.deliveryTracker
        "${delivery.apiUrl} ${delivery.project}#${item.ref.number}"
    }
}

/** Computes the [insights], and what is counted [with] them (skeleton R38), again in the background, soon after the cache or the day has changed (insights R6), until the application stops. */
// shortcut: it looks at a counter every [pause]; have the store tell its changes once more than the insights follow them.
internal fun Application.followInsights(insights: Insights, err: (String) -> Unit, pause: Duration = 10.seconds, with: suspend () -> Unit = {}) {
    val following = launch(Dispatchers.Default) {
        var said: String? = null
        while (true) {
            val failure = runCatching {
                insights.current()
                with()
                // Longer: the page has the others meanwhile (product R21).
                insights.same.compare()
                insights.current()
            }.exceptionOrNull()
            if (failure is CancellationException) throw failure
            // The page computes them too, and what stops both is said once.
            val text = failure?.let { it.message ?: "$it" }
            if (text != null && text != said) err("insights: $text")
            said = text
            delay(pause)
        }
    }
    monitor.subscribe(ApplicationStopped) { runBlocking { following.cancelAndJoin() } }
}
