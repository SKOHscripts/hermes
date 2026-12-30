package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.backlog.EntryTracking
import com.skohscripts.hermes.core.behindAccess
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.linked
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.deliveryTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

/** How many trackers a refresh reads at once (product R8). */
private const val READ_AT_ONCE = 4

/** How long a refresh, or a reading of the history, waits in all for one tracker whose limit of requests is reached (product R9). */
private const val PATIENCE_SECONDS = 60L

/** The waits that one tracker may ask for during one refresh or one reading of its history (product R9). */
internal class Patience {
    private var left = PATIENCE_SECONDS

    /** What [read] gives, asked again after the wait the tracker names, as long as the waits fit in the patience left. */
    // shortcut: a list cut by the limit is read again from its first page; keep the pages read if a tracker reaches its limit at each refresh.
    suspend fun <T> read(read: suspend () -> T): T {
        while (true) {
            try {
                return read()
            } catch (e: TrackerException) {
                val asked = (e.reason as? TrackerError.LimitReached)?.seconds?.coerceAtLeast(1) ?: throw e
                if (asked > left) throw e
                left -= asked
                delay(asked.seconds)
            }
        }
    }
}

/**
 * A delivery tracker of the product as HERMES reaches it: the [tracker] of its [profile], its [dryRun] and its [record];
 * [name] is the one the pages give it, `null` when the product has no other (product R2, R3); [elsewhere] gives what reads the work items
 * of other projects in its texts (R18).
 */
internal class Reached(
    val profile: Profile, val tracker: DeliveryTracker, val dryRun: DryRun, val record: Record? = null, val name: String? = null,
    private val elsewhere: () -> FarReader? = { null },
    /** Those of its work items that moved, as last told (product R11): what a reading after a write leaves out. */
    val moved: (List<WorkItem>) -> Map<Long, String> = { emptyMap() },
    /** Those of its cached work items that the pages and the figures read (product R71). */
    val counted: (List<WorkItem>) -> List<WorkItem> = { it },
) {
    /** The address of [path] for this tracker, which a number alone never reaches when the product has several (product R4). */
    fun at(path: String): String = listOfNotNull(path, name).joinToString("/")

    val workItems: String get() = at("/work-items")

    /** How the cache follows the entry days of its work items (storage R19), as the product is known now. */
    fun tracking(): EntryTracking = profile.tracking(elsewhere())

    fun ref(number: Long) = ItemRef(name, number)

    /** The value that names an item in a form: `lib#12`, or `12` in a product of one tracker. */
    fun value(number: Long) = "${ref(number)}".removePrefix("#")

    /** [text] as a page says it of this tracker: "lib: …", or [text] alone in a product of one (product R43). */
    fun said(text: String) = if (name == null) text else "$name${colon()}$text"

    /** The name of a thing of this tracker, which another may have too: "2.0 · lib", or [name] alone in a product of one (product R43). */
    fun named(name: String) = listOfNotNull(name, this.name).joinToString(" · ")

    /** What a page says of this tracker, one of several, that [error] stopped HERMES from reading [at] that time (product R6, R8, R9). */
    fun unread(error: TrackerError, at: Instant = Instant.now()): String {
        val named = profile.deliveryTracker.name
        val wait = (error as? TrackerError.LimitReached)?.seconds
        return when {
            error is TrackerError.NoToken -> message("product.noToken", named)
            wait != null -> message("product.waits", named, localTime(at.plusSeconds(wait)))
            else -> message("product.unread", named, error.message)
        }
    }

    /** The place on a page of what it shows of each tracker: "waiting-lib", or [id] alone in a product of one (product R43). */
    fun place(id: String) = listOfNotNull(id, name).joinToString("-")

    /** Whether a page whose filter "Tracker" keeps those [names], all when there are none, shows this one (product R43). */
    fun keptBy(names: List<String>): Boolean = names.isEmpty() || name in names
}

/** The tracker that the page "Links" covers (product R49), among all those of the product. */
internal val List<Reached>.linked: Reached get() = this[map { it.profile }.linked()]

/** How long before the last read of those a page counts a reading is old enough to be said (product R10). */
private val OLD_AFTER = java.time.Duration.ofHours(24)

/**
 * "site read on <day>" for each of the [counted] trackers that [readAt] dates more than 24 hours before the last of them
 * (product R10); one never read has no day, and is not compared.
 */
internal fun oldReadings(counted: List<Reached>, readAt: (Reached) -> Instant?): List<String> {
    val read = counted.mapNotNull { one -> readAt(one)?.let { one to it } }
    val latest = read.maxOfOrNull { it.second } ?: return emptyList()
    return read.filter { java.time.Duration.between(it.second, latest) > OLD_AFTER }.map { (one, at) -> message("product.readOn", one.name.orEmpty(), "${dayOf(at)}") }
}

/** [oldReadings] of the trackers [counted], from the last reading that the store keeps of each. */
internal fun LocalStore.oldReadings(counted: List<Reached>): List<String> =
    oldReadings(counted) { one -> one.profile.deliveryTracker.let { refreshedAt(it.apiUrl, it.project) } }

/** Those of the [names] of a page that an address [asked] for (product R43): all of them, none, or a name that is not one filter nothing. */
internal fun keptTrackers(asked: List<String>, names: List<String>): List<String> = names.filter { it in asked }.takeIf { it.size < names.size }.orEmpty()

/**
 * The profile that each tracker of the product is recorded with in the learning base (machine-learning R7): the learning
 * sources are read through the first one, and a project of the product, which has a record of its own, is none.
 */
// shortcut: a source is a path without a tracker; when it can name one, each tracker gets its own (product R8).
internal fun Product.recorded(): List<Profile> = trackers.mapIndexed { index, one ->
    val own = trackers.filter { it.deliveryTracker.apiUrl == one.deliveryTracker.apiUrl }.map { it.deliveryTracker.project }
    one.copy(learning = one.learning?.let { it.copy(sources = if (index == 0) it.sources - own.toSet() else emptyList()) })
}

/**
 * The delivery trackers of [product] as HERMES reaches them (product R6, R7), in its order: each has a connector that
 * asks for its own token of [tokens] and no other, behind its lock of [dryRuns] and its access, and its record in the one
 * learning base of [stores]. The connectors of the learning sources have the token of the first.
 */
// The one place that builds a connector that can write: the pages know it behind the lock of the dry run only, whichever it is
// (dry-run R1). The connector of `hermes shadow` is built with a plan, and sends none (providers R33).
internal fun reach(product: Product, tokens: List<LiveSecret>, dryRuns: List<DryRun>, stores: Stores, client: (apiUrl: String) -> HttpClient): List<Reached> {
    val recorded = product.recorded()
    return product.trackers.mapIndexed { index, one ->
        val settings = one.deliveryTracker
        val record = if (index == 0) stores.record else stores.record?.of(recorded[index])
        // The connector of a learning source refuses every write, whatever the dry run says (machine-learning R7).
        record?.connect = sourceConnector { source -> deliveryTracker(settings, tokens[index]::give, client(settings.apiUrl), source) }
        record?.elsewhere = { source -> stores.store.farReader(product.trackers, one, source) }
        val counted = { items: List<WorkItem> -> stores.store.counted(items, one, product.trackers) }
        record?.counted = counted
        val connector = deliveryTracker(settings, tokens[index]::give, client(settings.apiUrl), descriptionWrites = descriptionWrites(one, stores.store))
        // The access of the profile stands first: a read-only tracker says so, whatever the dry run says (product R7).
        Reached(
            one, behindAccess(settings, dryRuns[index].lock(connector)), dryRuns[index], record, settings.name.takeIf { product.trackers.size > 1 },
            elsewhere = { stores.store.farReader(product.trackers, one) },
            moved = { items -> if (product.trackers.size < 2) emptyMap() else stores.store.movedAway(items, one, product.trackers) },
            counted = counted,
        )
    }.also { all -> stores.record?.products = { stores.store.releaseBook(all)?.counts.orEmpty() } }
}

/** What a refresh did of one tracker: the [counts] of what it read, or the [error] that stopped it at [at]. */
internal class Refreshed(val of: Reached, val counts: RefreshCounts? = null, val error: TrackerError? = null, private val at: Instant = Instant.now()) {
    /** What the page says of a tracker that was not read (product R6, R8, R9), `null` for one that was; the only one of its product has no name to say. */
    fun unread(store: LocalStore): String? {
        if (error == null) return null
        if (of.name == null) return message("refresh.failed", error.message)
        val what = of.unread(error, at)
        if (error is TrackerError.NoToken) return what
        return "$what " + (store.refreshTime(of.profile.deliveryTracker)?.let { message("product.dataFrom", it) } ?: message("product.neverRead"))
    }

    /** What to do about it (providers R46), `null` too when nothing repairs it. */
    val advice: Advice? get() = error?.let(of::whatToDo)
}

/**
 * Refreshes the cache of every tracker of the product (product R8): the trackers are read side by side, and each is kept
 * as soon as it is read, one at a time. One that fails keeps what its last reading gave, and stops no other. The links lead to all
 * the trackers of the [product] (R18), of which the [trackers] to read may be a part.
 */
internal suspend fun refreshProduct(trackers: List<Reached>, store: LocalStore, product: List<Reached> = trackers): List<Refreshed> = readProduct(trackers, store, product).also { all ->
    val read = all.filter { it.counts != null }.map { it.of }
    // One copy of the base for them all, once each is recorded (machine-learning R42), one replay of its past (R64), then their first readings (R57).
    read.firstOrNull()?.record?.backUp()
    read.firstOrNull()?.record?.replay()
    for (one in read) one.record?.catchUp(one.tracker, store)
    // Once all are read: a product release counts the work items of several (product R69).
    if (read.isNotEmpty()) withContext(Dispatchers.IO) { store.followReleases(product) }
}

private suspend fun readProduct(trackers: List<Reached>, store: LocalStore, product: List<Reached>): List<Refreshed> = coroutineScope {
    val places = Semaphore(READ_AT_ONCE)
    val keeping = Mutex()
    trackers.map { one ->
        async {
            try {
                val (since, read) = places.withPermit { store.reading() to readProject(one.tracker, forRecord = one.record?.readsComments == true, withLinks = one.takesLinks) { patience, items -> store.movedFrom(one, product.map { it.profile }, patience, items) } }
                Refreshed(one, keeping.withLock { read.keep(store, one.profile.deliveryTracker, one.tracking(), one.record, since) { store.keepLinks(one, read, product) } })
            } catch (e: TrackerException) {
                Refreshed(one, error = e.reason)
            }
        }
    }.awaitAll()
}

/** The counts of the trackers read, added up (product R8); `null` when none was. */
internal fun List<Refreshed>.done(): String? = mapNotNull { it.counts }.takeIf { it.isNotEmpty() }
    ?.let { counts -> message("refresh.done", counts.sumOf { it.items }, counts.sumOf { it.open }, counts.sumOf { it.closed }, counts.sumOf { it.pruned }) }

/** What the next page says of a refresh: the counts of the trackers read, added up, then a sentence for each of the others (product R8); each of those goes to [err] too. */
internal suspend fun List<Refreshed>.said(store: LocalStore, err: (String) -> Unit): Said {
    val unread = withContext(Dispatchers.IO) { mapNotNull { it.unread(store) } }
    unread.forEach { err("refresh: $it") }
    return Said((listOfNotNull(done()) + unread).joinToString(" "), failed = unread.isNotEmpty(), advice = mapNotNull { it.advice })
}
