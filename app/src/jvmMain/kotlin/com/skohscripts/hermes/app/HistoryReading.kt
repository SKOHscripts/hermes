package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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

/** How long a limit of the tracker that names no wait stops a reading of the history (storage R30). */
private const val UNSAID_WAIT_SECONDS = 60L

/**
 * Where a reading of a history stands (storage R26): the work items [read] out of the [items] cached, and the [seconds] that the others
 * take while it runs, or [until] when it waits. [error] is what stopped it last.
 */
internal class Standing(val read: Int, val items: Int, val seconds: Int? = null, val until: Instant? = null, val error: String? = null)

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
    /** How a try ended: its [counts] when it went to the end of the history, or the sentence that says what [stopped] it and the [advice] about that. */
    private class Ended(val counts: BackfillCounts? = null, val stopped: String? = null, val advice: Advice? = null)

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val opened = now()
    private val tries = ConcurrentHashMap<Reached, Deferred<Ended>>()
    private val standings = ConcurrentHashMap<Reached, Standing>()

    /** Where the reading of [one] stands, `null` when none runs or waits. */
    fun of(one: Reached): Standing? = standings[one]

    /** Starts what is due, beside the caller. */
    fun start() {
        background.launch { for (one in trackers) if (due(one)) read(one) }
    }

    /**
     * Reads the history of every tracker that has one and was refreshed (storage R26): a reading that waits goes on, one that went to its end
     * starts again. What the next page says once they have all ended or stopped, `null` when one still runs.
     */
    suspend fun ask(): Said? {
        val asked = withContext(Dispatchers.IO) { trackers.filter { it.hasHistory && dataOf(it) != null }.map { read(it, anew = true) } }
        val ended = withTimeoutOrNull(patience) { asked.awaitAll() } ?: return null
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
        val last = store.historyReadAt(delivery.apiUrl, delivery.project)
        return last == null || store.cutReading(delivery) != null || now() >= last.plus(HISTORY_STALE_DAYS.toLong(), ChronoUnit.DAYS)
    }

    /** The reading of [one] that runs, or a new one: with [anew], of every work item unless the last one stopped. */
    private fun read(one: Reached, anew: Boolean = false): Deferred<Ended> = tries.compute(one) { _, running ->
        running?.takeIf { it.isActive } ?: background.async {
            val delivery = one.profile.deliveryTracker
            if (anew && store.cutReading(delivery) == null) store.forgetHistory(delivery)
            attempt(one)
        }
    }!!

    private suspend fun attempt(one: Reached): Ended {
        val before = of(one)
        val start = TimeSource.Monotonic.markNow()
        var first: Int? = null
        try {
            val counts = backfillHistory(one.tracker, store, one.profile.deliveryTracker, one.profile.dependencies, one.profile.requestLink, one.record) { read, items ->
                val done = read - (first ?: read.also { first = it })
                val left = if (done <= 0) null else ceil(start.elapsedNow().toDouble(DurationUnit.SECONDS) / done * (items - read)).toInt()
                standings[one] = Standing(read, items, seconds = left, error = before?.error)
            }
            standings.remove(one)
            return Ended(counts)
        } catch (e: CancellationException) {
            standings.remove(one)
            throw e
        } catch (e: Throwable) {
            // Whatever it is, nobody waits for this reading: it is said, and the reading goes on later.
            val reason = (e as? TrackerException)?.reason
            val why = reason?.message ?: e.message ?: "$e"
            val reached = of(one)
            val limit = reason as? TrackerError.LimitReached
            // A try that read nothing would stop again at once.
            val seconds = if (limit != null && reached != null && reached.read > (first ?: reached.read)) limit.seconds ?: UNSAID_WAIT_SECONDS else maxOf(REST_SECONDS, limit?.seconds ?: 0)
            val rests = Standing(reached?.read ?: 0, reached?.items ?: 0, until = now().plusSeconds(seconds), error = why)
            standings[one] = rests
            val said = if (trackers.size == 1 || reason == null) message("backfill.failed", why) else one.unread(reason)
            if (why != before?.error) err("history: $said")
            val stopped = currentCoroutineContext().job
            background.launch {
                stopped.join()
                pause(seconds)
                // Somebody may have made it go on meanwhile.
                if (of(one) === rests) read(one)
            }
            return Ended(stopped = said, advice = reason?.let { one.whatToDo(it) })
        }
    }
}
