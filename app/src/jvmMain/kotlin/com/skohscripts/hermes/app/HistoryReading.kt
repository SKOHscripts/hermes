package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.TimeSource
import kotlin.time.toJavaInstant

/** How long a limit of the tracker that names no wait stops a reading of the history (storage R30). */
private const val UNSAID_WAIT_SECONDS = 60L

/** When the requests that a reading leaves to the others are all that is left (storage R32): it goes on once the tracker counts again, at [until]. */
private class Spared(val until: Instant) : Exception()

/**
 * When this tracker counts its requests again from nothing, once no more of them are left than the part [spared] of its limit, a fifth unless
 * said (storage R32); `null` as long as more are left, or when the tracker does not say (providers R48).
 */
internal fun DeliveryTracker.sparedUntil(now: Instant, spared: (limit: Long) -> Long = { it / 5 }): Instant? =
    allowance?.takeIf { it.left <= spared(it.limit) }?.until?.toJavaInstant()?.takeIf { it > now }

/**
 * Where a reading of a history stands (storage R26): the work items [read] out of the [items] cached, and the [seconds] that the others
 * take while it runs, or [until] when it waits. [error] is what stopped it last, `null` when it leaves requests to the others. One that is
 * [queued] waits for its turn at its address (R33).
 */
internal class Standing(val read: Int, val items: Int, val seconds: Int? = null, val until: Instant? = null, val error: String? = null, val queued: Boolean = false)

/**
 * The readings of the history behind the pages (storage R30), of each of the [trackers] that has one: by themselves when they are due, or
 * when somebody asks, whom [patience] keeps waiting at most. One that stops goes on after a [pause].
 */
internal class HistoryReading(
    private val trackers: List<Reached>,
    private val store: LocalStore,
    private val err: (String) -> Unit,
    private val patience: Duration = 1.seconds,
    private val pause: suspend (seconds: Long) -> Unit = { delay(it.seconds) },
    private val now: () -> Instant = Instant::now,
) : AutoCloseable {
    /**
     * How a try ended: its [counts] when it went to the end of the history, or the sentence that says what [stopped] it and the [advice] about
     * that; none of them when it leaves requests to the others.
     */
    private class Ended(val counts: BackfillCounts? = null, val stopped: String? = null, val advice: Advice? = null)

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val opened = now()
    private val tries = ConcurrentHashMap<Reached, Deferred<Ended>>()
    private val standings = ConcurrentHashMap<Reached, Standing>()

    /** Those whose reading somebody asked for, until it ends (storage R32). */
    private val wanted: MutableSet<Reached> = ConcurrentHashMap.newKeySet()

    /** The turn at each address, whose trackers share the limit of an account (storage R33). */
    private val turns = trackers.associate { it.profile.deliveryTracker.apiUrl to Mutex() }

    /** Where the reading of [one] stands, `null` when none runs or waits. */
    fun of(one: Reached): Standing? = standings[one]

    /** How far the history of [one] is, while it is read to its end for the first time (storage R30): what the pages without its releases say of it, `null` at any other time. */
    fun progress(one: Reached): String? = of(one)?.takeIf { it.items > 0 && one.profile.deliveryTracker.run { store.historyReadAt(apiUrl, project) } == null }?.let { stands ->
        message(if (one.tracker.pages == null) "backfill.past" else "backfill.past.open", stands.read, stands.items, stands.seconds?.let { message("backfill.left", spell(it)) }.orEmpty())
    }

    /** Starts what is due, beside the caller. */
    fun start() {
        background.launch { for (one in trackers) read(one) { due(one) } }
    }

    /**
     * Reads the history of every tracker that has one and was refreshed (storage R26): a reading that waits goes on, one that went to its end
     * starts again. What the next page says once they have all ended or stopped, `null` when one still runs or leaves requests to the others.
     */
    suspend fun ask(): Said? {
        val asked = withContext(Dispatchers.IO) { trackers.filter { it.hasHistory && dataOf(it) != null }.mapNotNull { read(it, anew = true) } }
        val ended = withTimeoutOrNull(patience) { asked.awaitAll() }?.takeUnless { all -> all.any { it.counts == null && it.stopped == null } } ?: return null
        val read = ended.mapNotNull { it.counts }
        val stopped = ended.mapNotNull { it.stopped }
        val done = when {
            read.any { it.items + it.skipped > 0 } -> message("backfill.done", read.sumOf { it.items }, read.sumOf { it.releases }, read.sumOf { it.stays }, read.sumOf { it.skipped })
            stopped.isEmpty() -> message("backfill.empty")
            else -> null
        }
        return Said((listOfNotNull(done) + stopped).joinToString(" "), failed = stopped.isNotEmpty(), advice = ended.mapNotNull { it.advice })
    }

    /** Stops the readings, which keep what they read, before the stores close. */
    override fun close() = runBlocking { background.coroutineContext.job.cancelAndJoin() }

    private val Reached.hasHistory get() = Capability.HISTORY in tracker.capabilities

    private fun dataOf(one: Reached): Instant? = one.profile.deliveryTracker.let { store.refreshedAt(it.apiUrl, it.project) }

    private fun due(one: Reached): Boolean {
        val delivery = one.profile.deliveryTracker
        val data = dataOf(one)
        // One of this start of HERMES that waits goes on in its time: the clock of the pause may have slept with the machine.
        of(one)?.let { return it.until != null && now() >= it.until }
        if (!one.hasHistory || data == null || delivery.refreshAfterHours == 0 && data < opened) return false
        // From data to data, not by the clock: beside the refresh that is due too, a reading may end on the old cache, without what changed since.
        val read = store.historyDataAt(delivery.apiUrl, delivery.project)
        return read == null || store.cutReading(delivery) != null || ChronoUnit.DAYS.between(dayOf(read), dayOf(data)) >= HISTORY_STALE_DAYS
    }

    /**
     * The try of [one] that runs, or a new one when [wants] agrees, which waits for its turn (storage R33); `null` without either. With [anew],
     * somebody asks for it: it reads every work item, unless the last one stopped. No other try of [one] starts or [end]s meanwhile.
     */
    private fun read(one: Reached, anew: Boolean = false, wants: () -> Boolean = { true }): Deferred<Ended>? = tries.compute(one) { _, running ->
        if (anew) wanted += one
        running?.takeIf { it.isActive } ?: if (!wants()) null else background.async {
            val delivery = one.profile.deliveryTracker
            val turn = turns.getValue(delivery.apiUrl)
            if (!turn.tryLock()) {
                val before = of(one)
                standings[one] = Standing(before?.read ?: 0, before?.items ?: 0, error = before?.error, queued = true)
                turn.lock()
            }
            // A try that stops ends here, before its rest: the next one has the turn meanwhile.
            try {
                if (anew && store.cutReading(delivery) == null) store.forgetHistory(delivery)
                attempt(one)
            } finally {
                turn.unlock()
            }
        }
    }

    /** Ends the try of [one], which [rests] now, or went to the end of the history: who learns it from [of] may start the next one at once. */
    private fun end(one: Reached, rests: Standing?) {
        tries.compute(one) { _, _ ->
            if (rests != null) {
                standings[one] = rests
            } else {
                standings.remove(one)
                wanted -= one
            }
            null
        }
    }

    /** Ends the try of [one], which goes on after [seconds]; [error] is what stopped it, if anything did. */
    private fun rest(one: Reached, seconds: Long, error: String?) {
        val reached = of(one)
        val rests = Standing(reached?.read ?: 0, reached?.items ?: 0, until = now().plusSeconds(seconds), error = error)
        end(one, rests)
        background.launch {
            pause(seconds)
            // Somebody may have made it go on meanwhile.
            read(one) { of(one) === rests }
        }
    }

    private suspend fun attempt(one: Reached): Ended {
        val before = of(one)
        val start = TimeSource.Monotonic.markNow()
        var first: Int? = null
        // What a synchronisation of the product can ask of this address: the links of every open work item, and the lists.
        val synchronisation by lazy {
            trackers.map { it.profile.deliveryTracker }.filter { it.apiUrl == one.profile.deliveryTracker.apiUrl }.flatMap { store.workItems(it.apiUrl, it.project) }
                .let { items -> items.count { it.state == WorkItemState.OPEN } + items.size / 10L }
        }
        try {
            val counts = backfillHistory(one.tracker, store, one.profile.deliveryTracker, one.profile.dependencies, one.profile.requestLink, one.record) { read, items, asks ->
                val done = read - (first ?: read.also { first = it })
                val left = if (done <= 0) null else ceil(start.elapsedNow().toDouble(DurationUnit.SECONDS) / done * (items - read)).toInt()
                standings[one] = Standing(read, items, seconds = left, error = before?.error)
                // One that the whole limit cannot hold is refused whatever is left.
                if (asks) one.tracker.sparedUntil(now()) { limit -> maxOf(limit / if (one in wanted) 10 else 5, synchronisation.takeIf { it < limit } ?: 0L) }?.let { throw Spared(it) }
            }
            end(one, rests = null)
            // The past of the releases is dated by this history (machine-learning R64), and it corrects the dates of every tracker (R19).
            one.record?.replay()
            background.launch { for (each in trackers) each.record?.forecastsAgain(store) }
            return Ended(counts)
        } catch (e: CancellationException) {
            standings.remove(one)
            throw e
        } catch (e: Spared) {
            // The tracker names its end to the second.
            rest(one, ChronoUnit.SECONDS.between(now(), e.until) + 1, error = null)
            return Ended()
        } catch (e: Throwable) {
            // Whatever it is, nobody waits for this reading: it is said, and the reading goes on later.
            val reason = (e as? TrackerException)?.reason
            val why = reason?.message ?: e.message ?: "$e"
            val reached = of(one)
            val limit = reason as? TrackerError.LimitReached
            // A try that read nothing would stop again at once.
            val seconds = if (limit != null && reached != null && reached.read > (first ?: reached.read)) limit.seconds ?: UNSAID_WAIT_SECONDS else maxOf(REST_SECONDS, limit?.seconds ?: 0)
            val said = if (trackers.size == 1 || reason == null) message("backfill.failed", why) else one.unread(reason)
            if (why != before?.error) err("history: $said")
            if (reason is TrackerError.AccessDenied) one.record?.historyRefused()
            rest(one, seconds, why)
            return Ended(stopped = said, advice = reason?.let { one.whatToDo(it) })
        }
    }
}
