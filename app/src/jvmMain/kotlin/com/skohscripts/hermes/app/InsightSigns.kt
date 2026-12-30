package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.VERSION_ORDER
import com.skohscripts.hermes.core.insights.DateMove
import com.skohscripts.hermes.core.insights.Insight
import com.skohscripts.hermes.core.insights.InsightItem
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.LateRelease
import com.skohscripts.hermes.core.insights.Pace
import com.skohscripts.hermes.core.insights.ProductParts
import com.skohscripts.hermes.core.insights.Reliability
import com.skohscripts.hermes.core.insights.Replay
import com.skohscripts.hermes.core.insights.SIGN_ITEMS
import com.skohscripts.hermes.core.insights.UNLIKELY
import com.skohscripts.hermes.core.insights.holdsTooMuch
import com.skohscripts.hermes.core.insights.isEndOfYear
import com.skohscripts.hermes.core.insights.publicLate
import com.skohscripts.hermes.core.insights.publicWorth
import com.skohscripts.hermes.core.insights.reliability
import com.skohscripts.hermes.core.insights.tooShort
import com.skohscripts.hermes.core.insights.trendReplays
import com.skohscripts.hermes.core.insights.trends
import com.skohscripts.hermes.core.learning.Change
import com.skohscripts.hermes.core.learning.releaseEnd
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.PRODUCT
import com.skohscripts.hermes.core.product.ReleaseCount
import com.skohscripts.hermes.core.product.TrackerRelease
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import java.time.LocalDate

/** Why a kind that predicts is not checked in a tracker, for the releases of the product or in the whole product (insights R17). */
internal enum class SignUnread { NOT_RECORDED, READING, YOUNG, NO_PAST, NO_PRODUCT_PAST, COMPUTING, NO_SUBJECT, TOO_SHORT, NO_PACE, END_OF_YEAR, FOLLOWED, NOTHING_WAITS }

/**
 * What the signs say of the product (insights § The kinds): the [insights], the trackers where K4 is [unread], each with the reason, those where
 * it did not pass its gate, [hidden], with what it was worth there (R9), `null` standing for the releases of the product, and the kinds that did not pass theirs over the whole product, [notRight].
 * The releases of the product that are due and not counted whole are [uncounted]: K4 is not checked for them (R17).
 */
internal class Signed(
    val insights: List<Insight>, val unread: Map<Reached?, SignUnread>, val hidden: Map<Reached?, Reliability>, val notRight: Map<InsightKind, Reliability>,
    /** The corrected chance of each release that was read, held or not, by its tracker and its title, and that of each release of the product (R13). */
    val chances: Map<Pair<String?, String>, Int>, val productChances: Map<Long, Int>,
    val uncounted: List<ReleaseCount>,
    /** The trackers where K10 is not checked, each with the reason, `null` for all of them. */
    val noPace: Map<Reached?, SignUnread>,
    /** The kinds of the whole product whose past is too short, each with the first day on which it may be checked, when one is known (R17). */
    val tooShort: Map<InsightKind, kotlinx.datetime.LocalDate?>,
)

/**
 * The signs of the [kinds] that predict (insights § The kinds): K4, in each of the trackers of [all] whose releases HERMES shows and over those of the [product], K5 to K8 over all
 * of them, and K10 in each, less what asks something of those who work in the trackers that are only [followed] (insights R15), on what [read] gives of their work items and of what they wait for. They are kept in memory until the cache of [store], the day or the past that their chances rest on
 * changes, and are drawn in the background: no page waits for them (insights R6).
 */
internal class Signs(private val product: List<Reached>, all: List<Reached>, private val followed: Set<Reached>, kinds: Set<InsightKind>, private val store: LocalStore, private val today: () -> LocalDate, private val read: suspend () -> ItemsRead) {
    /** Those where K4 is looked for. */
    val trackers: List<Reached> = if (InsightKind.K4 in kinds) all.filter { Part.RELEASES in it.profile.deliveryTracker.parts } else emptyList()

    /** The kinds that the cache alone tells, for the whole product, and whether K10 is looked for. */
    private val trends = kinds intersect publicWorth.keys - InsightKind.K10
    private val drops = InsightKind.K10 in kinds

    private val namesFollowed = followed.map { it.name }.toSet()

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
        val unread = mutableMapOf<Reached?, SignUnread>()
        val hidden = mutableMapOf<Reached?, Reliability>()
        val chances = mutableMapOf<Pair<String?, String>, Int>()
        val productChances = mutableMapOf<Long, Int>()
        val uncounted = mutableListOf<ReleaseCount>()
        val read = read()
        for (one in trackers - followed) {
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
                    if (here.signHere && !here.passes) hidden[one] = here else insights += withContext(Dispatchers.Default) { late(one, read, day, chances) { reliability(replays, publicLate(it)) } }
                }
            }
        }
        val pastOfProduct = trackers.firstNotNullOfOrNull { it.record?.past }?.ofProduct
        val ofProduct = if (read.items.values.sumOf { it.size } < SIGN_ITEMS) emptyList() else lateProduct(read, day, insights.mapNotNull { it.release }.associateBy { it.tracker to it.title }, productChances, uncounted) { if (pastOfProduct?.releases.orEmpty().none { it.project == PRODUCT }) unread[null] = SignUnread.NO_PRODUCT_PAST }
        val replays = pastOfProduct?.chancesHeld(PRODUCT).orEmpty().map { (chance, held) -> Replay(chance < UNLIKELY, !held) }
        val worth = reliability(replays, publicLate(0))
        if (worth.signHere && !worth.passes) hidden[null] = worth else {
            // The same trouble is said once: that of the whole says it for its parts due on the same day.
            insights.removeAll { one -> one.release!!.let { part -> ofProduct.any { it.release!!.due == part.due && (part.tracker to part.title) in it.release!!.parts } } }
            insights += ofProduct.map { it.copy(reliability = reliability(replays, publicLate(it.release!!.chance))) }
        }
        val notRight = withContext(Dispatchers.Default) {
            val items = read.items.values.flatten()
            val worth = trendReplays(items, day, trends, namesFollowed).mapValues { (kind, replays) -> reliability(replays, publicWorth.getValue(kind)) }
            insights += trends(items, day, worth.filterValues { it.passes }.keys, namesFollowed).map { it.copy(reliability = worth.getValue(it.fact.kind)) }
            worth.filterValues { !it.passes }.toMutableMap()
        }
        val tooShort = withContext(Dispatchers.Default) { tooShort(read.items.values.flatten(), day, trends, namesFollowed) }
        val noPace = mutableMapOf<Reached?, SignUnread>()
        if (drops) {
            val (found, worth) = withContext(Dispatchers.Default) { drops(read, day, noPace) }
            if (worth.passes) insights += found else notRight[InsightKind.K10] = worth
        }
        last = asked to Signed(insights, unread, hidden, notRight, chances, productChances, uncounted, noPace, tooShort)
    }

    /** K10 in each tracker that is [read], on the last whole day before it was: without what was done since, its pace would seem to drop. With what it was worth over all of them, and [noPace], where it is not checked [today]. */
    private fun drops(read: ItemsRead, today: kotlinx.datetime.LocalDate, noPace: MutableMap<Reached?, SignUnread>): Pair<List<Insight>, Reliability> {
        val paces = read.items.map { (one, items) -> Triple(one, minOf(today, store.readOn(one) ?: today).minus(1, DateTimeUnit.DAY), Pace(items)) }
        val worth = reliability(paces.flatMap { (_, day, pace) -> pace.replays(day) }, publicWorth.getValue(InsightKind.K10))
        if (isEndOfYear(today)) noPace[null] = SignUnread.END_OF_YEAR
        else for ((one, day, pace) in paces) if (isEndOfYear(day)) noPace[one] = SignUnread.END_OF_YEAR else if (!pace.isKnown(day)) noPace[one] = SignUnread.NO_PACE
        else if (one in followed && read.waitingFor(one) == 0) noPace[one] = SignUnread.NOTHING_WAITS
        val checked = if (null in noPace) emptyList() else paces.filter { it.first !in noPace }
        return checked.mapNotNull { (one, day, pace) -> pace.drop(day, one.profile.holidays(day), !one.profile.dependencies?.workflowStates.isNullOrEmpty(), if (one in followed) read.waitingFor(one) else null)?.copy(reliability = worth) } to worth
    }

    /** K4 on [day]: the open releases of the tracker [of] that hold too much, by due date, among what is [read] of it, each with what the kind was [worth] for its chance; the [chances] of all of them are kept. */
    private suspend fun late(of: Reached, read: ItemsRead, day: kotlinx.datetime.LocalDate, chances: MutableMap<Pair<String?, String>, Int>, worth: (Int) -> Reliability): List<Insight> {
        val delivery = of.profile.deliveryTracker
        val known = read.items.getValue(of)
        val (milestones, releases) = withContext(Dispatchers.IO) { store.milestones(delivery.apiUrl, delivery.project) to store.releasesOf(of, read.cached.getValue(of), day) }
        val learned = Learned(of.record?.project, of.record?.past)
        val places by lazy { toDoOrder(listOf(of), read, "$day") }
        return releases.rows.mapNotNull { row ->
            // Once the due date has passed, nothing is left to predict.
            val due = row.dueDate?.takeIf { it >= day && row.milestone?.open != false } ?: return@mapNotNull null
            val dates = learned.corrected(releases, row) ?: return@mapNotNull null
            val chance = dates.chance?.also { chances[of.name to row.release] = it }?.takeIf { it < UNLIKELY } ?: return@mapNotNull null
            val left = known.leftIn(row.release).sortedBy { places[it.ref] ?: Int.MAX_VALUE }
            val end = releaseEnd(row, dates)!!
            val next = milestones.after(row.release, row.milestone?.dueDate)
            val late = LateRelease(of.name, row.release, due, chance, left.map { it.ref }.toSet(), dates.p85, listOfNotNull(next?.let { of.name to it }).toMap())
            holdsTooMuch(late, left) { without -> releases.scenario(row, end, dates.correction, Change(without.map { it.number }.toSet())).end?.chance }.copy(reliability = worth(chance))
        }
    }

    /**
     * K4 on [day] for the releases of the product (insights § The kinds): those that hold too much among what is [read], in the order they were made.
     * The [chances] of all of them are kept, as those that are not counted whole, [uncounted], and [noPast] is told when one could be checked and had no chance, for want of a delivered one.
     * The releases of the trackers that hold too much are the [late] ones.
     */
    private suspend fun lateProduct(read: ItemsRead, day: kotlinx.datetime.LocalDate, late: Map<Pair<String?, String>, LateRelease>, chances: MutableMap<Long, Int>, uncounted: MutableList<ReleaseCount>, noPast: () -> Unit): List<Insight> {
        val known = trackers.flatMap { read.items.getValue(it) }.associateBy { it.ref }
        val (lines, dates) = withContext(Dispatchers.IO) {
            val book = store.keptReleases(product, read.cached)
            val names = trackers.map { it.name }
            val (whole, partial) = book?.counts.orEmpty().filter { one -> one.due.let { it != null && it.date >= day } && one.milestones.all { it.source!!.name in names } }.partition { it.complete }
            uncounted += partial
            val counts = whole.filter { one -> one.remaining > 0 && one.left().all { it in known } }
            if (counts.isEmpty()) return@withContext emptyList<ReleaseLine>() to null
            val cached = product.associateWith { read.cached[it] ?: store.workItemsOf(it) }
            counts.map { book!!.line(it, day) } to ProductDates(store, product, cached, waitingRows(product, cached, store, LocalDate.parse("$day")), day, shared = false)
        }
        val places by lazy { toDoOrder(trackers, read, "$day") }
        return withContext(Dispatchers.Default) {
            lines.mapNotNull { line ->
                val count = line.count
                val dated = dates!!.of(line)
                val corrected = dated.corrected ?: return@mapNotNull null
                val chance = (corrected.chance ?: return@mapNotNull null.also { noPast() }).also { chances[line.release.id] = it }.takeIf { it < UNLIKELY } ?: return@mapNotNull null
                val parts: List<Pair<String?, TrackerRelease>> = count.milestones.map { it.source!!.name to it.release!! }
                // What a parent brings stays under it, whatever release its tracker gives it.
                val brought = count.parts.filter { it.release == null }.flatMap { it.items }.map { it.ref }.toSet()
                val next = parts.groupBy({ it.first }, { it.second }).mapNotNull { (name, own) ->
                    val last = own.maxWith(compareBy(nullsFirst()) { it.dueDate })
                    val delivery = trackers.first { it.name == name }.profile.deliveryTracker
                    store.milestones(delivery.apiUrl, delivery.project).after(last.title, last.dueDate?.toString(), own.map { it.title }.toSet())?.let { name to it }
                }.toMap()
                val made = ProductParts(line.release.id, parts.map { (name, release) -> name to release.title }.toSet(), count.due!!.from?.let { it.source!!.name to it.title }, corrected.p85?.let { count.moves(it, late) }.orEmpty())
                val left = count.left().map(known::getValue).sortedBy { places[it.ref] ?: Int.MAX_VALUE }
                val waiting = dated.unheld.filter { it.planned != null }.mapNotNull { known[ItemRef(it.wait.tracker, it.wait.item.number)] }.distinct()
                val release = LateRelease(null, line.release.name, count.due!!.date, chance, count.left(), corrected.p85, next, product = made, waiting = waiting)
                holdsTooMuch(release, left, { it.ref !in brought && it.ref.tracker !in namesFollowed }) { without -> dated.scenario(Asked(without = without.map { "$it" }))?.end?.chance }
            }
        }
    }

    /** The place of each open work item in the whole list of "To do" of these trackers [of], together: what waits comes after what can start, and what a label leaves out of the list has none. */
    private fun toDoOrder(of: List<Reached>, read: ItemsRead, day: String): Map<ItemRef, Int> =
        OneList(of.map { toDoModel(it, read.cached.getValue(it), read.links[it], store, oneOffLimit = 0, day) }, day).places
}

/** The open work items of the team that wait for an open one of the tracker [of], which is only followed (insights R15). */
private fun ItemsRead.waitingFor(of: Reached): Int {
    val open = items.getValue(of).filter { !it.lifted }.map { it.ref }.toSet()
    return all.count { one -> !one.followed && !one.lifted && one.blockers.any { it in open } }
}

/** The day of the last refresh of the tracker [one], `null` when it was never read. */
internal fun LocalStore.readOn(one: Reached): kotlinx.datetime.LocalDate? =
    one.profile.deliveryTracker.let { refreshedAt(it.apiUrl, it.project) }?.let { kotlinx.datetime.LocalDate.parse("${dayOf(it)}") }

/** The releases of the tracker [of] on [day], from its work items [cached], as their pages give them. */
internal fun LocalStore.releasesOf(of: Reached, cached: List<WorkItem>, day: kotlinx.datetime.LocalDate): Releases = of.profile.deliveryTracker.let { delivery ->
    releases(of.profile, cached, milestones(delivery.apiUrl, delivery.project), day, stateDurations(delivery.apiUrl, delivery.project), historyReadAt(delivery.apiUrl, delivery.project) != null)
}

/** The work items that remain in what a release of the product counts. */
internal fun ReleaseCount.left(): Set<ItemRef> = items.filterNot { it.done }.map { it.ref }.toSet()

/** The milestones of a release of the product whose due date moves with its own, [to] its cautious date (insights § The kinds): those due on its day, and those that are [late] by themselves, each to its own cautious date. */
private fun ReleaseCount.moves(to: kotlinx.datetime.LocalDate, late: Map<Pair<String?, String>, LateRelease>): List<DateMove> = milestones.mapNotNull { part ->
    val release = part.release!!.takeIf { one -> one.open && part.items.any { !it.done } } ?: return@mapNotNull null
    val due = release.dueDate ?: return@mapNotNull null
    val name = part.source!!.name
    val day = if (due == this.due!!.date) to else late[name to release.title]?.date?.let { minOf(it, to) }
    day?.takeIf { it > due }?.let { DateMove(name, release.title, release.number, due, it) }
}

/** What remains of the [release] of a tracker among its work items, as the facts read them (insights § The kinds). */
internal fun List<InsightItem>.leftIn(release: String): List<InsightItem> = filter { !it.lifted && it.item.milestone == release }

/** The release that follows the [release] due on that day, among the open ones of its tracker, but for those [apart] (insights K4): the next one due, else the next version without a date; `null` without any. */
private fun List<Milestone>.after(release: String, due: String?, apart: Set<String> = emptySet()): String? {
    val others = filter { it.open && it.title != release && it.title !in apart }
    return (others.filter { one -> due != null && one.dueDate.orEmpty() > due }.minByOrNull { it.dueDate!! } ?: others.filter { it.dueDate == null && VERSION_ORDER.compare(it.title, release) > 0 }.minWithOrNull(compareBy(VERSION_ORDER) { it.title }))?.title
}
