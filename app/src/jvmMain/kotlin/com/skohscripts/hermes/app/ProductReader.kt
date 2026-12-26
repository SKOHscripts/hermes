package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.storage.LocalStore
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

/** How long a refresh waits in all for one tracker whose limit of requests is reached (product R9). */
private const val PATIENCE_SECONDS = 60L

/** The waits that one tracker may ask for during one refresh (product R9). */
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

/** A delivery tracker of the product as HERMES reaches it: the [tracker] of its [profile], `null` without its secret (product R6), and its [record]. */
internal class Reached(val profile: Profile, val tracker: DeliveryTracker?, val record: Record? = null)

/** What a refresh did of one tracker: the [counts] of what it read, or the [error] that stopped it at [at]; neither without its secret. */
internal class Refreshed(val of: Reached, val counts: RefreshCounts? = null, val error: TrackerError? = null, private val at: Instant = Instant.now()) {
    /** What the page says of a tracker that was not read (product R6, R8, R9), `null` for one that was; the only one of its product, [alone], has no name to say. */
    fun unread(store: LocalStore, alone: Boolean): String? {
        if (counts != null) return null
        val settings = of.profile.deliveryTracker
        if (error == null) return message("product.noToken", settings.name)
        if (alone) return message("refresh.failed", error.message)
        val wait = (error as? TrackerError.LimitReached)?.seconds
        val what = if (wait != null) message("product.waits", settings.name, localTime(at.plusSeconds(wait))) else message("product.unread", settings.name, error.message)
        return "$what " + (store.refreshTime(settings)?.let { message("product.dataFrom", it) } ?: message("product.neverRead"))
    }
}

/**
 * Refreshes the cache of every tracker of the product (product R8): the trackers are read side by side, and each is kept
 * as soon as it is read, one at a time. One that fails keeps what its last reading gave, and stops no other.
 */
internal suspend fun refreshProduct(trackers: List<Reached>, store: LocalStore): List<Refreshed> = coroutineScope {
    val places = Semaphore(READ_AT_ONCE)
    val keeping = Mutex()
    trackers.map { one ->
        async {
            val tracker = one.tracker ?: return@async Refreshed(one)
            try {
                val read = places.withPermit { readProject(tracker, forRecord = one.record?.readsComments == true) }
                Refreshed(one, keeping.withLock { read.keep(tracker, store, one.profile.deliveryTracker, one.profile.tracking(), one.record) })
            } catch (e: TrackerException) {
                Refreshed(one, error = e.reason)
            }
        }
    }.awaitAll()
}

/** What the next page says of a refresh: the counts of the trackers read, added up, then a sentence for each of the others (product R8); each of those goes to [err] too. */
internal suspend fun List<Refreshed>.said(store: LocalStore, err: (String) -> Unit): Said {
    val unread = withContext(Dispatchers.IO) { mapNotNull { it.unread(store, alone = size == 1) } }
    unread.forEach { err("refresh: $it") }
    val counts = mapNotNull { it.counts }
    val read = if (counts.isEmpty()) null else message("refresh.done", counts.sumOf { it.items }, counts.sumOf { it.open }, counts.sumOf { it.closed }, counts.sumOf { it.pruned })
    return Said((listOfNotNull(read) + unread).joinToString(" "), failed = unread.isNotEmpty())
}
