package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.VERSION_ORDER
import com.skohscripts.hermes.core.insights.Insight
import com.skohscripts.hermes.core.insights.InsightItem
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.LateRelease
import com.skohscripts.hermes.core.insights.Reliability
import com.skohscripts.hermes.core.insights.Replay
import com.skohscripts.hermes.core.insights.SIGN_ITEMS
import com.skohscripts.hermes.core.insights.UNLIKELY
import com.skohscripts.hermes.core.insights.holdsTooMuch
import com.skohscripts.hermes.core.insights.publicLate
import com.skohscripts.hermes.core.insights.publicWorth
import com.skohscripts.hermes.core.insights.reliability
import com.skohscripts.hermes.core.insights.trendReplays
import com.skohscripts.hermes.core.insights.trends
import com.skohscripts.hermes.core.learning.Change
import com.skohscripts.hermes.core.learning.releaseEnd
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Why a kind that predicts is not checked in a tracker, or in the whole product (insights R17). */
internal enum class SignUnread { NOT_RECORDED, READING, YOUNG, NO_PAST, COMPUTING, NO_SUBJECT }

/**
 * What the signs say of the product (insights § The kinds): the [insights], the trackers where K4 is [unread], each with the reason, those where
 * it did not pass its gate, [hidden], with what it was worth there (R9), and the kinds that did not pass theirs over the whole product, [notRight].
 */
internal class Signed(val insights: List<Insight>, val unread: Map<Reached, SignUnread>, val hidden: Map<Reached, Reliability>, val notRight: Map<InsightKind, Reliability>)

/**
 * The signs of the [kinds] that predict (insights § The kinds): K4, in each of the trackers of [all] whose releases HERMES shows, and K5 to K8 over all
 * of them, on what [read] gives of their work items and of what they wait for. They are kept in memory until the cache of [store], the day or the past that their chances rest on
 * changes, and are drawn in the background: no page waits for them (insights R6).
 */
internal class Signs(all: List<Reached>, kinds: Set<InsightKind>, private val store: LocalStore, private val today: () -> LocalDate, private val read: suspend () -> ItemsRead) {
    /** Those where K4 is looked for. */
    val trackers: List<Reached> = if (InsightKind.K4 in kinds) all.filter { Part.RELEASES in it.profile.deliveryTracker.parts } else emptyList()

    /** The kinds that the cache alone tells, for the whole product. */
    private val trends = kinds intersect publicWorth.keys

    private val computing = Mutex()

    @Volatile
    private var last: Pair<List<Any?>, Signed>? = null

    // Read before the cache: a change that comes in between is seen the next time.
    private fun asked(): List<Any?> = listOf(store.changes, today()) + trackers.map { it.record?.past }

    /** What the last computation gave, `null` before the first one, and whether nothing has changed since. */
    fun now(): Pair<Signed?, Boolean> = last.let { it?.second to (it?.first == asked()) }

    /** Draws the signs again when what they read has changed. */
    suspend fun compute() = computing.withLock {
        val asked = asked()
        if (last?.first == asked) return@withLock
        val day = kotlinx.datetime.LocalDate.parse("${today()}")
        val insights = mutableListOf<Insight>()
        val unread = mutableMapOf<Reached, SignUnread>()
        val hidden = mutableMapOf<Reached, Reliability>()
        val read = read()
        for (one in trackers) {
            val items = read.items.getValue(one)
            val (project, past) = one.record?.project to one.record?.past?.past
            val own = if (past == null || project == null) emptyList() else past.releases.filter { it.project == project }
            when {
                project == null -> unread[one] = SignUnread.NOT_RECORDED
                past == null -> unread[one] = SignUnread.READING
                items.size < SIGN_ITEMS -> unread[one] = SignUnread.YOUNG
                own.isEmpty() -> unread[one] = SignUnread.NO_PAST
                else -> {
                    // The statement is that a release will be late: it came true when the chance did not hold.
                    val replays = past.chancesHeld(project).map { (chance, held) -> Replay(chance < UNLIKELY, !held) }
                    val here = reliability(replays, publicLate(0))
                    if (here.signHere && !here.passes) hidden[one] = here else insights += withContext(Dispatchers.Default) { late(one, items, read.links[one], day) { reliability(replays, publicLate(it)) } }
                }
            }
        }
        val notRight = withContext(Dispatchers.Default) {
            val items = read.items.values.flatten()
            val worth = trendReplays(items, day, trends).mapValues { (kind, replays) -> reliability(replays, publicWorth.getValue(kind)) }
            insights += trends(items, day, worth.filterValues { it.passes }.keys).map { it.copy(reliability = worth.getValue(it.fact.kind)) }
            worth.filterValues { !it.passes }
        }
        last = asked to Signed(insights, unread, hidden, notRight)
    }

    /** K4 on [day]: the open releases of the tracker [of] that hold too much, by due date, among its work items [known] and their [links], each with what the kind was [worth] for its chance. */
    private suspend fun late(of: Reached, known: List<InsightItem>, links: TrackerLinks?, day: kotlinx.datetime.LocalDate, worth: (Int) -> Reliability): List<Insight> {
        val delivery = of.profile.deliveryTracker
        val cached = known.map { it.item }
        val (milestones, releases) = withContext(Dispatchers.IO) { store.milestones(delivery.apiUrl, delivery.project) to store.releasesOf(of, cached, day) }
        val learned = Learned(of.record?.project, of.record?.past)
        val places by lazy { toDoOrder(of, cached, links, "$day") }
        return releases.rows.mapNotNull { row ->
            // Once the due date has passed, nothing is left to predict.
            val due = row.dueDate?.takeIf { it >= day && row.milestone?.open != false } ?: return@mapNotNull null
            val dates = learned.corrected(releases, row) ?: return@mapNotNull null
            val chance = dates.chance?.takeIf { it < UNLIKELY } ?: return@mapNotNull null
            val left = known.leftIn(row.release).sortedBy { places[it.ref.number] ?: Int.MAX_VALUE }
            val end = releaseEnd(row, dates)!!
            val late = LateRelease(of.name, row.release, due, chance, left.map { it.ref.number }.toSet(), dates.p85, milestones.after(row.release, row.milestone?.dueDate))
            holdsTooMuch(late, left) { without -> releases.scenario(row, end, dates.correction, Change(without)).end?.chance }.copy(reliability = worth(chance))
        }
    }

    /** The place of each open work item in the whole list of "To do" of the tracker [of]: what waits comes after what can start, and what a label leaves out of the list has none. */
    private fun toDoOrder(of: Reached, cached: List<WorkItem>, links: TrackerLinks?, day: String): Map<Long, Int> {
        val plan = OneList(listOf(toDoModel(of, cached, links, store, oneOffLimit = 0, day)), day).plan
        return (plan.queues.flatMap { queue -> queue.lines.map { it.line.item } } + plan.waiting.flatMap { it.group.items }).distinct().withIndex().associate { (place, item) -> item to place }
    }
}

/** The releases of the tracker [of] on [day], from its work items [cached], as their pages give them. */
internal fun LocalStore.releasesOf(of: Reached, cached: List<WorkItem>, day: kotlinx.datetime.LocalDate): Releases = of.profile.deliveryTracker.let { delivery ->
    releases(of.profile, cached, milestones(delivery.apiUrl, delivery.project), day, stateDurations(delivery.apiUrl, delivery.project), historyReadAt(delivery.apiUrl, delivery.project) != null)
}

/** What remains of the [release] of a tracker among its work items, as the facts read them (insights § The kinds). */
internal fun List<InsightItem>.leftIn(release: String): List<InsightItem> = filter { !it.lifted && it.item.milestone == release }

/** The release that follows the [release] due on that day, among the open ones of its tracker (insights K4): the next one due, else the next version without a date; `null` without any. */
private fun List<Milestone>.after(release: String, due: String?): String? {
    val others = filter { it.open && it.title != release }
    return (others.filter { one -> due != null && one.dueDate.orEmpty() > due }.minByOrNull { it.dueDate!! } ?: others.filter { it.dueDate == null && VERSION_ORDER.compare(it.title, release) > 0 }.minWithOrNull(compareBy(VERSION_ORDER) { it.title }))?.title
}
