package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.insights.Insight
import com.skohscripts.hermes.core.insights.InsightItem
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.LateRelease
import com.skohscripts.hermes.core.insights.LinksUnread
import com.skohscripts.hermes.core.insights.byWeight
import com.skohscripts.hermes.core.insights.facts
import com.skohscripts.hermes.core.insights.insightItems
import com.skohscripts.hermes.core.insights.kinds
import com.skohscripts.hermes.core.insights.linksUnread
import com.skohscripts.hermes.core.insights.themeKey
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

/** What the insights read (insights § The kinds): the [items] of each tracker, the trackers where what waits for what is [unread], each with the reason (R17), and the [links] of the others with one another (R15). */
internal class ItemsRead(val items: Map<Reached, List<InsightItem>>, val unread: Map<Reached, LinksUnread>, val links: Map<Reached, TrackerLinks>)

/** The characters of a day, `YYYY-MM-DD`. */
private const val DAY_LENGTH = 10

/** An insight in force: the [subject] that names it in its answers (insights R11), and the day that HERMES first saw it (R6). */
internal class Pointed(val insight: Insight, val subject: String, val since: LocalDate) {
    val kind: InsightKind get() = insight.fact.kind
}

/** What the insights say of as many work items [read]: those in force, the heaviest first (insights R5), what is [unread] and the [links] of what they read, and what the signs gave, `null` until they are drawn. */
internal class Found(val read: Int, val insights: List<Pointed>, val unread: Map<Reached, LinksUnread>, val links: Map<Reached, TrackerLinks>, val signed: Signed?)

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

    /** What predicts, in the background (insights R6), less what the profile hides. */
    val signs = Signs(trackers, kinds, store, today, ::itemsRead)

    private val computing = Mutex()
    private var kept: Pair<List<Any?>, Found>? = null

    fun of(item: InsightItem): Reached = trackers.first { it.name == item.ref.tracker }

    /** What the facts say now: computed again when the cache or the day has changed since. */
    suspend fun current(): Found = computing.withLock {
        // Read before the cache: a change that comes in between is seen the next time.
        val (day, compared, signed) = Triple(today(), same.now(), signs.now())
        val asked = listOf(store.changes, day, compared) + signed.toList()
        kept?.takeIf { it.first == asked }?.second ?: withContext(Dispatchers.Default) { found("$day", compared, signed.first, signed.second) }.also { kept = asked to it }
    }

    private suspend fun itemsRead(): ItemsRead {
        val (cached, links, unread) = withContext(Dispatchers.IO) {
            val cached = trackers.associateWith { store.workItemsOf(it) }
            Triple(cached, store.linksOf(product, cached), trackers.mapNotNull { one -> one.profile.linksUnread(store.keepsLinks(one))?.let { one to it } }.toMap())
        }
        val said = withContext(Dispatchers.IO) { trackers.associateWith(store::subjectLabels) }
        val together = trackers.map { it.name }.toSet()
        val items = cached.mapValues { (one, items) ->
            insightItems(items, one.profile, one.name, one.profile.deliveryTracker.workItemLink, one.profile.requestLink, links[one], one !in unread, together, said.getValue(one))
        }
        return ItemsRead(items, unread, links)
    }

    private suspend fun found(day: String, compared: Compared?, signed: Signed?, upToDate: Boolean): Found {
        val answers = withContext(Dispatchers.IO) { store.answersOf(product.map { it.profile }) }
        val read = itemsRead()
        val items = read.items.values.flatten()
        val works = sameWorks(compared?.found.orEmpty(), items.associate { it.ref to it.item }, answers.apart, answers.same)
        val named = byWeight(facts(items, day, settings.holdsAtLeast, kinds, works) + stillHeld(signed, read)).associateBy { it.fact.kind to subjectOf(it) }
        // Until the texts are compared, a K3 that is not found is not one that left; nor is a sign until the signs are drawn on what is read now.
        val unknown = setOfNotNull(InsightKind.K3.takeIf { compared == null && same.compares }, InsightKind.K4.takeIf { signed?.unread.orEmpty().containsValue(SignUnread.READING) }) + if (upToDate) emptySet() else kinds.filter { it.predicts }
        val since = withContext(Dispatchers.IO) { store.seeInsights(named.keys, day, unknown) }
        return Found(items.size, named.map { (name, one) -> Pointed(one, name.second, LocalDate.parse(since.getValue(name))) }, read.unread, read.links, signed)
    }

    /** What was [signed] and is still true of what is [read] now, while the signs are drawn again: the same work left in a release due on the same day, or work items whose state, release and labels are the same. */
    private suspend fun stillHeld(signed: Signed?, read: ItemsRead): List<Insight> {
        val now by lazy { read.items.values.flatten().associateBy { it.ref } }
        fun InsightItem.told() = Triple(item.state, item.milestone, item.labels)
        return signed?.insights.orEmpty().mapNotNull { one ->
            val release = one.release
            if (release != null) stillLate(one, release, read)
            else if (one.others.all { now[it.ref]?.told() == it.told() }) one.copy(others = one.others.map { now.getValue(it.ref) })
            else null
        }
    }

    private suspend fun stillLate(one: Insight, release: LateRelease, read: ItemsRead): Insight? {
        val of = trackers.first { it.name == release.tracker }
        val left = read.items.getValue(of).leftIn(release.title).associateBy { it.ref }
        val due = withContext(Dispatchers.IO) { store.milestones(of.profile.deliveryTracker.apiUrl, of.profile.deliveryTracker.project) }.firstOrNull { it.title == release.title }?.dueDate ?: left.values.firstNotNullOfOrNull { it.item.milestoneDueDate }
        return if (left.keys.map { it.number }.toSet() == release.left && due?.take(DAY_LENGTH) == "${release.due}") one.copy(others = one.others.map { left.getValue(it.ref) }) else null
    }

    /** Whether the last refresh read the links that the tracker of [one] holds (product R18). */
    private fun LocalStore.keepsLinks(one: Reached) = one.takesLinks && linksRead(one.profile.deliveryTracker)

    /** What names [one] from one computation to the next: its fact and the work items or the release it is about, or the trackers it was read in and its theme or type, by the address of their tracker, which outlives the name that the profile gives it. */
    private fun subjectOf(one: Insight): String {
        fun at(tracker: String?) = trackers.first { it.name == tracker }.profile.deliveryTracker.let { "${it.apiUrl} ${it.project}" }
        one.trend?.let { trend -> return (listOf("${one.fact}") + trend.byTracker.keys.map(::at).sorted() + listOfNotNull(trend.subject?.key)).joinToString(" ") }
        return one.release?.let { "${one.fact} ${at(it.tracker)} ${it.title}" } ?: one.about.joinToString(" ", "${one.fact} ") { "${at(it.ref.tracker)}#${it.ref.number}" }
    }
}

/** Whether it is a K7 or a K8 of the theme of that [name], in one of the [trackers] (insights § Where an insight is shown). */
internal fun Insight.isOfTheme(name: String, trackers: Collection<String?>): Boolean = trend?.subject?.key == themeKey(name) && this.trackers.any { it in trackers }

/** Computes the [insights], and what is counted [with] them (skeleton R38), again in the background, soon after the cache or the day has changed (insights R6), until the application stops. */
// shortcut: it looks at a counter every [pause]; have the store tell its changes once more than the insights follow them.
internal fun Application.followInsights(insights: Insights, err: (String) -> Unit, pause: Duration = 10.seconds, with: suspend () -> Unit = {}) {
    val following = launch(Dispatchers.Default) {
        var said: String? = null
        while (true) {
            val failure = runCatching {
                insights.current()
                with()
                insights.signs.compute()
                insights.current()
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
