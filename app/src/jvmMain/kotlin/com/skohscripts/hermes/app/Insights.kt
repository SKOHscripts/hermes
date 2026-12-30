package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.insights.Effect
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
import com.skohscripts.hermes.core.product.ItemRef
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

/**
 * What the insights read (insights § The kinds): the [items] of each tracker, the trackers where what waits for what is [unread], each with the reason (R17), and the [links] of the others
 * with one another (R15); the facts read those [taken] in "To do" from another tracker too.
 */
internal class ItemsRead(val items: Map<Reached, List<InsightItem>>, val unread: Map<Reached, LinksUnread>, val links: Map<Reached, TrackerLinks>, taken: List<InsightItem>) {
    /** What the facts are about. */
    val all: List<InsightItem> = items.values.flatten() + taken

    /** The work items of each tracker, as the cache holds them. */
    val cached: Map<Reached, List<WorkItem>> by lazy { items.mapValues { (_, those) -> those.map { it.item } } }
}

/** The characters of a day, `YYYY-MM-DD`. */
internal const val DAY_LENGTH = 10

/** An insight in force: the [subject] that names it in its answers (insights R11), and the day that HERMES first saw it (R6). */
internal class Pointed(val insight: Insight, val subject: String, val since: LocalDate) {
    val kind: InsightKind get() = insight.fact.kind
}

/** What the insights say of as many work items [read] in each tracker: those in force, the heaviest first (insights R5), what is [unread] and the [links] of what they read, and what the signs gave, `null` until they are drawn. */
internal class Found(val read: Map<Reached, Int>, val insights: List<Pointed>, val unread: Map<Reached, LinksUnread>, val links: Map<Reached, TrackerLinks>, val signed: Signed?)

/**
 * The insights over those [trackers] of the product whose parts hold the page of the work items, where the facts come from
 * (insights R14, product R48). They are kept in memory until the cache of [store] or the day changes (insights R6). What the suggestions change is computed in [limit] at most (R5).
 */
internal class Insights(private val product: List<Reached>, private val store: LocalStore, limit: Duration = 10.seconds, val today: () -> LocalDate = LocalDate::now) {
    val trackers: List<Reached> = product.filter { Part.BACKLOG in it.profile.deliveryTracker.parts }

    /** Those of the product where its team does not work: they say of these what concerns the others (insights R15). */
    val followed: Set<Reached> = product.onlyFollowed

    /** They belong to the product: each of its trackers has the same (insights R17). */
    val settings: InsightSettings = product.first().profile.insights
    val kinds: Set<InsightKind> = settings.kinds(trackers.size)

    /** The same work in several trackers, which K3 reads (insights K3). */
    val same = SameWorks(product, store, today)

    /** The work items as a person searches them, read again in the background as the insights are (machine-learning R30). */
    val similar = SimilarWorks(product, store, today)

    /** What predicts, in the background (insights R6), less what the profile hides. */
    val signs = Signs(product, trackers, followed, kinds, store, today, ::itemsRead)

    /** What the suggestions of the facts change to the releases, in the background (insights R5). */
    private val effects = Effects(trackers, store, limit, today, ::itemsRead)

    /** What came of those that a person answered (insights R13). */
    val outcomes = Outcomes(this, product, store, ::itemsRead)

    private val computing = Mutex()
    private var kept: Pair<List<Any?>, Found>? = null

    fun of(item: InsightItem): Reached = product.first { it.name == item.ref.tracker }

    /** What the facts say now: computed again when the cache or the day has changed since. */
    suspend fun current(): Found = computing.withLock {
        // Read before the cache: a change that comes in between is seen the next time.
        val (day, compared, signed) = Triple(today(), same.now(), signs.now())
        val asked = listOf(store.changes, day, compared, effects.now()) + signed.toList()
        kept?.takeIf { it.first == asked }?.second ?: withContext(Dispatchers.Default) { found("$day", compared, signed.first, signed.second) }.also { kept = asked to it }
    }

    /** Computes what the suggestions of the insights in force change, for the next ones to be weighed by it. */
    suspend fun weigh() = effects.compute(current().insights.map { it.insight })

    private suspend fun itemsRead(): ItemsRead {
        val taken = withContext(Dispatchers.IO) { store.taken(product) }
        val some = taken.here.filterKeys { it !in trackers }
        val here = trackers + some.keys
        val (cached, links, unread) = withContext(Dispatchers.IO) {
            val cached = here.associateWith { taken.items(it, store) }
            Triple(cached, store.linksOf(product, cached), here.mapNotNull { one -> one.profile.linksUnread(store.keepsLinks(one))?.let { one to it } }.toMap())
        }
        val said = withContext(Dispatchers.IO) { here.associateWith(store::subjectLabels) }
        val together = trackers.map { it.name }.toSet()
        val refs = taken.here.flatMap { (one, those) -> those.keys.map(one::ref) }.toSet()
        val items = cached.mapValues { (one, items) ->
            insightItems(items, one.profile, one.name, one.profile.deliveryTracker.workItemLink, one.profile.requestLink, links[one], one !in unread, together, said.getValue(one), refs, one in followed)
        }
        return ItemsRead(items.filterKeys { it in trackers }, unread.filterKeys { it in trackers }, links, some.keys.flatMap { takenOf(items.getValue(it), refs) })
    }

    /** Those of the [items] of a tracker that are [taken] in "To do" (work-queues R43): what one waits for there, and that nobody took, makes it wait as a request does. */
    private fun takenOf(items: List<InsightItem>, taken: Set<ItemRef>): List<InsightItem> {
        val lifted = items.filter { it.lifted }.map { it.ref }.toSet()
        return items.filter { it.ref in taken }.map { one ->
            val (outside, read) = one.blockers.partition { it.tracker == one.ref.tracker && it !in taken }
            one.copy(blockers = read, requests = one.requests || !lifted.containsAll(outside))
        }
    }

    private suspend fun found(day: String, compared: Compared?, signed: Signed?, upToDate: Boolean): Found {
        val answers = withContext(Dispatchers.IO) { store.answersOf(product.map { it.profile }) }
        val read = itemsRead()
        val works = sameWorks(compared?.found.orEmpty(), read.all.associate { it.ref to it.item }, answers.apart, answers.same)
        val facts = facts(read.all, day, settings.holdsAtLeast, kinds, works).map { one -> effects.weigh(one) { it.stands(read) } }
        val named = byWeight(facts + stillHeld(signed, read)).associateBy { it.fact.kind to subjectOf(it) }
        // Until the texts are compared, a K3 that is not found is not one that left; nor is a sign until the signs are drawn on what is read now.
        val unknown = setOfNotNull(InsightKind.K3.takeIf { compared == null && same.compares }, InsightKind.K4.takeIf { signed?.unread.orEmpty().containsValue(SignUnread.READING) }) + if (upToDate) emptySet() else kinds.filter { it.predicts }
        val since = withContext(Dispatchers.IO) { store.seeInsights(named.keys, day, unknown) }
        return Found(read.items.mapValues { it.value.size }, named.map { (name, one) -> Pointed(one, name.second, LocalDate.parse(since.getValue(name))) }, read.unread, read.links, signed)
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
        val made = release.product
        val (left, due) = if (made == null) left(release.tracker, release.title, read) else ofProduct(made.id, read) ?: return null
        return if (left.keys == release.left && due == "${release.due}") one.copy(others = one.others.map { left.getValue(it.ref) }) else null
    }

    /** What is left in the release [id] of the product as it is [read] now, and the day it is due; `null` when it is set aside, or not counted whole. */
    private suspend fun ofProduct(id: Long, read: ItemsRead): Pair<Map<ItemRef, InsightItem>, String?>? {
        val count = withContext(Dispatchers.IO) { store.keptReleases(product, read.cached)?.counts?.firstOrNull { it.release.id == id && it.complete } } ?: return null
        val refs = count.left()
        return read.items.values.flatten().filter { it.ref in refs }.associateBy { it.ref } to count.due?.let { "${it.date}" }
    }

    private suspend fun Effect.stands(read: ItemsRead): Boolean = left(tracker, title, read).let { (now, on) -> now.keys == left && on == due?.toString() }

    /** What is left in the release [title] of a [tracker] as it is [read] now, and the day it is due. */
    private suspend fun left(tracker: String?, title: String, read: ItemsRead): Pair<Map<ItemRef, InsightItem>, String?> {
        val of = trackers.first { it.name == tracker }
        val left = read.items.getValue(of).leftIn(title).associateBy { it.ref }
        val due = withContext(Dispatchers.IO) { store.milestones(of.profile.deliveryTracker.apiUrl, of.profile.deliveryTracker.project) }.firstOrNull { it.title == title }?.dueDate ?: left.values.firstNotNullOfOrNull { it.item.milestoneDueDate }
        return left to due?.take(DAY_LENGTH)
    }

    /** Whether the last refresh read the links that the tracker of [one] holds (product R18). */
    private fun LocalStore.keepsLinks(one: Reached) = one.takesLinks && linksRead(one.profile.deliveryTracker)

    /** The address of a [tracker] and its project, which outlive the name that the profile gives it. */
    fun at(tracker: String?): String = product.first { it.name == tracker }.profile.deliveryTracker.let { "${it.apiUrl} ${it.project}" }

    /** What names [one] from one computation to the next: its fact and the work items or the release it is about, or the trackers it was read in and its theme or type, by the address of their tracker, which outlives the name that the profile gives it. */
    private fun subjectOf(one: Insight): String {
        one.trend?.let { trend -> return (listOf("${one.fact}") + trend.byTracker.keys.map(::at).sorted() + listOfNotNull(trend.subject?.key)).joinToString(" ") }
        one.release?.product?.let { return "${one.fact} product ${it.id}" }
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
                insights.weigh()
                insights.current()
                insights.outcomes.follow()
                // Longer: the page has the others meanwhile (product R21).
                insights.same.compare()
                insights.weigh()
                insights.current()
                insights.similar.read()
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
